package com.manacommunity.api.comm.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.comm.dto.CommWsDtos;
import com.manacommunity.api.comm.entity.CommOutboxEvent;
import com.manacommunity.api.comm.entity.CommOutboxEventId;
import com.manacommunity.api.comm.repository.CommOutboxEventRepository;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.platform.websocket.ChatEventRedisPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Transactional Outbox Service for reliable post-commit WebSocket fanout and async worker retries.
 * Guarantees that MESSAGE_ACK and MESSAGE_NEW are never emitted before PostgreSQL commits.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommOutboxService {

    private static final int MAX_RETRIES = 5;

    private final CommOutboxEventRepository outboxRepository;
    private final ChatEventRedisPublisher redisPublisher;
    private final ObjectMapper objectMapper;

    public CommOutboxEvent enqueue(UUID aggregateId, String eventType, Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            CommOutboxEvent event = CommOutboxEvent.builder()
                    .id(UuidV7Generator.next())
                    .createdAt(LocalDateTime.now())
                    .aggregateId(aggregateId)
                    .eventType(eventType)
                    .payloadJson(json)
                    .status("PENDING")
                    .retryCount(0)
                    .build();
            return outboxRepository.save(event);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize communication outbox event: " + eventType, e);
        }
    }

    /**
     * Registers a post-commit hook so WebSocket notifications and push domain events execute
     * strictly after PostgreSQL transaction commit.
     */
    public void runAfterCommit(Runnable action) {
        if (action == null) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        action.run();
                    } catch (Exception e) {
                        log.error("Post-commit communication dispatch error", e);
                    }
                }
            });
        } else {
            action.run();
        }
    }

    public void dispatchWsAfterCommit(String destination, CommWsDtos.CommWsEnvelope envelope, UUID outboxId, LocalDateTime outboxCreatedAt) {
        runAfterCommit(() -> {
            redisPublisher.publish(destination, envelope);
            if (outboxId != null && outboxCreatedAt != null) {
                markPublishedSafe(outboxId, outboxCreatedAt);
            }
        });
    }

    @Transactional
    public void markPublishedSafe(UUID outboxId, LocalDateTime createdAt) {
        try {
            outboxRepository.findById(new CommOutboxEventId(outboxId, createdAt)).ifPresent(ev -> {
                ev.setStatus("PUBLISHED");
                ev.setPublishedAt(LocalDateTime.now());
                outboxRepository.save(ev);
            });
        } catch (Exception e) {
            log.debug("Could not mark outbox event {} published: {}", outboxId, e.getMessage());
        }
    }

    @Scheduled(fixedDelay = 5_000)
    @Transactional
    public void processPendingOutbox() {
        List<CommOutboxEvent> due = outboxRepository.findDuePending(LocalDateTime.now(), PageRequest.of(0, 100));
        if (due.isEmpty()) return;

        for (CommOutboxEvent event : due) {
            try {
                // Skip events created under 2 seconds ago so normal afterCommit hooks finish first
                if (event.getCreatedAt().isAfter(LocalDateTime.now().minusSeconds(2))) {
                    continue;
                }
                CommWsDtos.CommWsEnvelope envelope = objectMapper.readValue(event.getPayloadJson(), CommWsDtos.CommWsEnvelope.class);
                if (envelope != null && envelope.conversationId() != null) {
                    redisPublisher.publish("/topic/comm/conversation/" + envelope.conversationId(), envelope);
                }
                event.setStatus("PUBLISHED");
                event.setPublishedAt(LocalDateTime.now());
                outboxRepository.save(event);
            } catch (Exception ex) {
                int retries = event.getRetryCount() + 1;
                event.setRetryCount(retries);
                event.setLastError(ex.getMessage() != null && ex.getMessage().length() > 490
                        ? ex.getMessage().substring(0, 490)
                        : ex.getMessage());
                if (retries >= MAX_RETRIES) {
                    event.setStatus("DEAD_LETTER");
                } else {
                    event.setNextAttemptAt(LocalDateTime.now().plusSeconds((long) Math.pow(2, retries)));
                }
                outboxRepository.save(event);
            }
        }
    }
}
