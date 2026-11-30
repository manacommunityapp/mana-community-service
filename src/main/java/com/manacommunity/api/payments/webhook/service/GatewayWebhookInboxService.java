package com.manacommunity.api.payments.webhook.service;

import com.manacommunity.api.payments.webhook.entity.GatewayWebhookInbox;
import com.manacommunity.api.payments.webhook.repository.GatewayWebhookInboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class GatewayWebhookInboxService {

    private static final int MAX_RETRIES = 5;
    private static final String STATUS_RECEIVED   = "RECEIVED";
    private static final String STATUS_PROCESSING = "PROCESSING";
    private static final String STATUS_PROCESSED  = "PROCESSED";
    private static final String STATUS_FAILED     = "FAILED";
    private static final String STATUS_DEAD       = "DEAD";

    private final GatewayWebhookInboxRepository inboxRepository;

    /**
     * Durably records a webhook on first receipt; returns the existing row on a duplicate
     * delivery so the caller can acknowledge without re-processing.
     *
     * @return the saved (or already-existing) inbox row
     */
    @Transactional
    public GatewayWebhookInbox receive(String gateway, String accountId,
                                        String eventId, String eventType,
                                        String payload) {
        Optional<GatewayWebhookInbox> existing =
                inboxRepository.findByGatewayAndAccountIdAndEventId(gateway, accountId, eventId);
        if (existing.isPresent()) {
            log.debug("Duplicate webhook ignored: gateway={} account={} event={} status={}",
                    gateway, accountId, eventId, existing.get().getStatus());
            return existing.get();
        }

        GatewayWebhookInbox inbox = GatewayWebhookInbox.builder()
                .gateway(gateway)
                .accountId(accountId)
                .eventId(eventId)
                .eventType(eventType)
                .payload(payload)
                .status(STATUS_RECEIVED)
                .build();
        GatewayWebhookInbox saved = inboxRepository.save(inbox);
        log.info("Webhook received: id={} gateway={} account={} event={} type={}",
                saved.getId(), gateway, accountId, eventId, eventType);
        return saved;
    }

    /** Marks an inbox row as successfully processed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markProcessed(Long inboxId) {
        inboxRepository.findById(inboxId).ifPresent(row -> {
            row.setStatus(STATUS_PROCESSED);
            row.setProcessedAt(LocalDateTime.now());
            inboxRepository.save(row);
        });
    }

    @Transactional
    public void completeProcessing(Long inboxId, boolean ok, String errorMessage) {
        if (ok) {
            markProcessed(inboxId);
        } else {
            markFailed(inboxId, errorMessage);
        }
    }

    /** Marks an inbox row as failed; moves it to DEAD after MAX_RETRIES exhausted. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markFailed(Long inboxId, String errorMessage) {
        inboxRepository.findById(inboxId).ifPresent(row -> {
            row.setRetryCount(row.getRetryCount() + 1);
            row.setErrorMessage(errorMessage);
            row.setStatus(row.getRetryCount() >= MAX_RETRIES ? STATUS_DEAD : STATUS_FAILED);
            inboxRepository.save(row);
            log.warn("Webhook processing failed: id={} retries={} status={} error={}",
                    inboxId, row.getRetryCount(), row.getStatus(), errorMessage);
        });
    }

    /**
     * Returns pending rows eligible for (re-)processing, ordered oldest first.
     * Callers process each row in its own transaction and call markProcessed / markFailed.
     */
    @Transactional(readOnly = true)
    public List<GatewayWebhookInbox> pendingForProcessing() {
        return inboxRepository.findByStatusAndRetryCountLessThanOrderByReceivedAtAsc(
                STATUS_RECEIVED, MAX_RETRIES);
    }

    @Transactional(readOnly = true)
    public List<GatewayWebhookInbox> failedForRetry() {
        return inboxRepository.findByStatusAndRetryCountLessThanOrderByReceivedAtAsc(
                STATUS_FAILED, MAX_RETRIES);
    }

    /**
     * Scheduled reconciliation: re-queues RECEIVED rows that have been sitting more
     * than 10 minutes without being picked up (e.g. the app crashed before processing).
     */
    @Scheduled(fixedDelay = 600_000)
    @Transactional
    public void requeueStuckRows() {
        LocalDateTime stuckBefore = LocalDateTime.now().minusMinutes(10);
        List<GatewayWebhookInbox> stuck = inboxRepository
                .findByStatusAndReceivedAtBefore(STATUS_PROCESSING, stuckBefore);
        stuck.forEach(row -> {
            row.setStatus(STATUS_RECEIVED);
            inboxRepository.save(row);
            log.warn("Requeued stuck webhook row id={} gateway={} event={}",
                    row.getId(), row.getGateway(), row.getEventId());
        });
    }
}
