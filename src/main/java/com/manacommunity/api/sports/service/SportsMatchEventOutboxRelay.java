package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.repository.SportsMatchEventOutboxRepository;
import com.manacommunity.api.sports.scheduler.SportsMatchEventOutbox;
import com.manacommunity.platform.websocket.SportsMatchRedisPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Transactional outbox relay for live sports scoring events.
 * Writes {@code PENDING} rows inside the scoring transaction and dispatches
 * Redis/WebSocket broadcasts only after commit, with scheduled retry on failures.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SportsMatchEventOutboxRelay {

    private static final int MAX_RETRIES = 10;

    private final SportsLiveScoreCacheService liveScoreCacheService;
    private final SportsMatchEventOutboxRepository outboxRepository;
    private final SportsMatchRedisPublisher redisPublisher;

    /**
     * Enqueues a {@code PENDING} outbox record within the active DB transaction
     * and schedules immediate dispatch after commit.
     */
    public SportsMatchEventOutbox enqueueAndSchedulePublish(Long matchId, String eventType, Object payload) {
        long seq = liveScoreCacheService.getNextSequence(matchId);
        SportsMatchEventOutbox saved = liveScoreCacheService.enqueuePendingOutbox(matchId, seq, eventType, payload);
        if (saved == null || saved.getId() == null) {
            return saved;
        }

        final Long outboxId = saved.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliverOutboxEntry(outboxId);
                }
            });
        } else {
            deliverOutboxEntry(outboxId);
        }
        return saved;
    }

    @Scheduled(fixedDelayString = "${sports.outbox.relay-delay-ms:2000}")
    public void relayPendingEvents() {
        List<SportsMatchEventOutbox> pending = outboxRepository
                .findTop50ByStatusInAndRetryCountLessThanOrderByCreatedAtAsc(
                        List.of("PENDING", "FAILED"), MAX_RETRIES);
        for (SportsMatchEventOutbox entry : pending) {
            deliverOutboxEntry(entry.getId());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean deliverOutboxEntry(Long outboxId) {
        if (outboxId == null) return false;
        SportsMatchEventOutbox entry = outboxRepository.findById(outboxId).orElse(null);
        if (entry == null || "PUBLISHED".equals(entry.getStatus()) || "DEAD_LETTER".equals(entry.getStatus())) {
            return false;
        }

        try {
            redisPublisher.publishSerializedStrict(entry.getPayload(), entry.getMatchId());
            entry.setStatus("PUBLISHED");
            entry.setPublishedAt(LocalDateTime.now());
            entry.setErrorMessage(null);
            outboxRepository.save(entry);
            return true;
        } catch (Exception ex) {
            int nextRetries = (entry.getRetryCount() != null ? entry.getRetryCount() : 0) + 1;
            entry.setRetryCount(nextRetries);
            entry.setStatus(nextRetries >= MAX_RETRIES ? "DEAD_LETTER" : "FAILED");
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            entry.setErrorMessage(msg.length() > 500 ? msg.substring(0, 500) : msg);
            outboxRepository.save(entry);
            log.warn("Outbox delivery failed id={} matchId={} retry={}: {}",
                    outboxId, entry.getMatchId(), nextRetries, entry.getErrorMessage());
            return false;
        }
    }
}
