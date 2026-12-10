package com.manacommunity.api.payments.service;

import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * Marks online payments that were started and never finished as EXPIRED, so they stop showing as pending.
 * {@code mana.payments.pending-expiry-days} sets how long to wait (default 7; 0 switches this off).
 * An expired order is still marked paid if the gateway reports the money later.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AbandonedPaymentExpiry {

    static final int MOST_PER_RUN = 500;

    private final PaymentOrderRepository orders;
    private final UnifiedPaymentOrderService payments;

    @Value("${mana.payments.pending-expiry-days:7}")
    private long days = 7;

    @Scheduled(cron = "0 30 2 * * *")
    public void run() {
        expire(OffsetDateTime.now());
    }

    int expire(OffsetDateTime now) {
        if (days <= 0) {
            return 0;
        }
        int expired = 0;
        for (PaymentOrder order : orders.findAbandoned(now.minusDays(days), PageRequest.of(0, MOST_PER_RUN))) {
            try {
                payments.markExpired(order.getIdempotencyKey());
                expired++;
            } catch (RuntimeException e) {
                // Usually the payment completed while we were looking; leave it for the next run.
                log.warn("Could not expire payment order {}: {}", order.getId(), e.getMessage());
            }
        }
        if (expired > 0) {
            log.info("Expired {} abandoned payment orders", expired);
        }
        return expired;
    }
}
