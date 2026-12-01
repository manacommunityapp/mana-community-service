package com.manacommunity.api.payments.webhook.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.cfbos.integrations.service.PaymentWebhookReconciliationService;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.webhook.entity.GatewayWebhookInbox;
import com.manacommunity.api.payments.webhook.repository.GatewayWebhookInboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Scheduled retry & replay processor for {@link GatewayWebhookInbox} rows in RECEIVED/FAILED status.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GatewayWebhookRetryScheduler {

    private final GatewayWebhookInboxService inboxService;
    private final GatewayWebhookInboxRepository inboxRepo;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private PaymentWebhookReconciliationService reconciliationService;

    @Autowired(required = false)
    private CashfreePaymentService cashfreePaymentService;

    public void setReconciliationService(PaymentWebhookReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    public void setCashfreePaymentService(CashfreePaymentService cashfreePaymentService) {
        this.cashfreePaymentService = cashfreePaymentService;
    }

    @Scheduled(fixedDelay = 120_000)
    @Transactional
    public void scheduledRetryFailedWebhooks() {
        processFailedWebhooks();
    }

    @Transactional
    public int processFailedWebhooks() {
        List<GatewayWebhookInbox> batch = inboxService.failedForRetry();
        int succeeded = 0;
        for (GatewayWebhookInbox row : batch) {
            if (dispatchSingle(row)) {
                succeeded++;
            }
        }
        return succeeded;
    }

    @Transactional
    public boolean replayById(Long inboxId) {
        GatewayWebhookInbox row = inboxRepo.findById(inboxId)
                .orElseThrow(() -> new IllegalArgumentException("Webhook inbox row not found: " + inboxId));
        return dispatchSingle(row);
    }

    private boolean dispatchSingle(GatewayWebhookInbox row) {
        try {
            Map<String, Object> parsed = objectMapper.readValue(row.getPayload(), new TypeReference<>() {});
            if (reconciliationService != null) {
                if ("RAZORPAY".equalsIgnoreCase(row.getGateway())) {
                    reconciliationService.processRazorpayWebhook(parsed, "INBOX_RETRY");
                }
            }
            if ("CASHFREE".equalsIgnoreCase(row.getGateway())) {
                if (cashfreePaymentService == null) {
                    throw new IllegalStateException("Cashfree webhook processing is unavailable");
                }
                cashfreePaymentService.processPreviouslyVerifiedWebhook(row.getPayload());
            }
            inboxService.markProcessed(row.getId());
            return true;
        } catch (Exception ex) {
            inboxService.markFailed(row.getId(), ex.getMessage());
            log.warn("Webhook retry failed for inboxId={} gateway={}: {}", row.getId(), row.getGateway(), ex.getMessage());
            return false;
        }
    }
}
