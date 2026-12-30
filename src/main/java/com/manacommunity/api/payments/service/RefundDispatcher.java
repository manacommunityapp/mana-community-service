package com.manacommunity.api.payments.service;

import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/**
 * Sends a started refund to where the money is.
 *
 * <p>{@link UnifiedPaymentOrderService#initiateRefund} only marks the ledger order REFUND_PENDING.
 * Once that commits, this sends a Cashfree refund (confirmed later by Cashfree's refund webhook,
 * which completes the order) or credits the Mana Pay wallet straight away. Other gateways (manual,
 * UPI direct) stay pending for the office to settle by hand.
 *
 * <p>A refund that could not be sent is retried every 15 minutes, up to {@value #MAX_ATTEMPTS} tries.
 * Each try first claims the order (optimistic lock), so two servers never send the same refund; and
 * Cashfree itself refuses a second refund on an order that is no longer paid.
 *
 * <p>Every refund started here records its amount. An order waiting for a refund with no recorded
 * amount was started by a server version that left refunds to the office, so it may already be settled
 * and the amount due is unknown: it is never sent automatically.
 */
@Slf4j
@Service
public class RefundDispatcher {

    static final int MAX_ATTEMPTS = 10;
    static final Set<PaymentGateway> SENDABLE = Set.of(
            PaymentGateway.CASHFREE, PaymentGateway.RAZORPAY, PaymentGateway.MANA_PAY);

    private final PaymentOrderRepository orders;
    private final ObjectProvider<CashfreePaymentService> cashfree;
    private final ObjectProvider<RazorpayPaymentService> razorpay;
    private final ObjectProvider<UnifiedPaymentOrderService> unified;
    private final TransactionTemplate newTx;

    /** While off, refunds through a provider wait unsent, without using up their tries. */
    @org.springframework.beans.factory.annotation.Value("${app.launch.gateway-refunds-enabled:true}")
    private boolean gatewayRefundsEnabled = true;

    public RefundDispatcher(PaymentOrderRepository orders,
                            ObjectProvider<CashfreePaymentService> cashfree,
                            ObjectProvider<UnifiedPaymentOrderService> unified,
                            PlatformTransactionManager txManager) {
        this(orders, cashfree, null, unified, txManager);
    }

    @Autowired
    public RefundDispatcher(PaymentOrderRepository orders,
                            ObjectProvider<CashfreePaymentService> cashfree,
                            ObjectProvider<RazorpayPaymentService> razorpay,
                            ObjectProvider<UnifiedPaymentOrderService> unified,
                            PlatformTransactionManager txManager) {
        this.orders = orders;
        this.cashfree = cashfree;
        this.razorpay = razorpay;
        this.unified = unified;
        this.newTx = new TransactionTemplate(txManager);
        this.newTx.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRefundRequested(UnifiedPaymentOrderService.RefundRequestedEvent event) {
        dispatch(event.orderId());
    }

    /** Retries refunds that were started but not sent (provider down, server restarted). */
    @Scheduled(fixedDelayString = "${payments.refund-retry-ms:900000}", initialDelayString = "${payments.refund-retry-initial-ms:120000}")
    public void retryUnsent() {
        List<Long> ids = newTx.execute(s -> orders.findUnsentRefunds(PaymentOrderStatus.REFUND_PENDING, SENDABLE, MAX_ATTEMPTS,
                OffsetDateTime.now().minusMinutes(5)));
        if (ids != null) ids.forEach(this::dispatch);
    }

    /** @return true when the refund was sent (Cashfree) or credited (Mana Pay) */
    public boolean dispatch(Long orderId) {
        PaymentOrder claimed;
        try {
            claimed = newTx.execute(s -> claim(orderId));
        } catch (ObjectOptimisticLockingFailureException e) {
            log.info("[Refund] order {} is being sent by another server", orderId);
            return false;
        }
        if (claimed == null) return false;

        BigDecimal amount = claimed.getPendingRefundAmount();
        try {
            if (claimed.getGateway() == PaymentGateway.CASHFREE) {
                CashfreePaymentService cf = cashfree != null ? cashfree.getIfAvailable() : null;
                if (cf == null) throw new IllegalStateException("Cashfree is not configured");
                cf.initiateRefund(claimed.getGatewayOrderId(), amount, "Refund for payment order " + orderId);
                newTx.executeWithoutResult(s -> recordSent(orderId));
            } else if (claimed.getGateway() == PaymentGateway.RAZORPAY) {
                RazorpayPaymentService rzp = razorpay != null ? razorpay.getIfAvailable() : null;
                if (rzp == null) throw new IllegalStateException("Razorpay is not configured");
                rzp.initiateRefund(claimed.getGatewayOrderId(), amount, "Refund for payment order " + orderId);
                newTx.executeWithoutResult(s -> recordSent(orderId));
            } else {
                // Mana Pay: markRefunded credits the wallet and completes the order in one step.
                newTx.executeWithoutResult(s -> {
                    PaymentOrder done = unified.getObject().markRefunded(orderId, amount);
                    done.setPendingRefundAmount(null);
                    done.setRefundRequestedAt(OffsetDateTime.now());
                    done.setRefundError(null);
                    orders.save(done);
                });
            }
            log.info("[Refund] order {} sent via {} amount={}", orderId, claimed.getGateway(), amount);
            return true;
        } catch (RuntimeException e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("[Refund] order {} not sent (try {}): {}", orderId, claimed.getRefundAttempts(), reason);
            newTx.executeWithoutResult(s -> recordFailure(orderId, reason));
            return false;
        }
    }

    /** Counts a try and returns the order, or null when there is nothing to send. */
    private PaymentOrder claim(Long orderId) {
        PaymentOrder o = orders.findById(orderId).orElse(null);
        if (o == null || o.getStatus() != PaymentOrderStatus.REFUND_PENDING || o.getRefundRequestedAt() != null
                || o.getPendingRefundAmount() == null
                || (o.getGateway() != PaymentGateway.MANA_PAY && !gatewayRefundsEnabled)
                || !SENDABLE.contains(o.getGateway())
                || (o.getGateway() != PaymentGateway.MANA_PAY && o.getGatewayOrderId() == null)
                || (o.getRefundAttempts() != null && o.getRefundAttempts() >= MAX_ATTEMPTS)) {
            return null;
        }
        o.setRefundAttempts((o.getRefundAttempts() == null ? 0 : o.getRefundAttempts()) + 1);
        return orders.saveAndFlush(o);
    }

    private void recordSent(Long orderId) {
        orders.findById(orderId).ifPresent(o -> {
            o.setRefundRequestedAt(OffsetDateTime.now());
            o.setRefundError(null);
            orders.save(o);
        });
    }

    private void recordFailure(Long orderId, String reason) {
        orders.findById(orderId).ifPresent(o -> {
            o.setRefundError(reason.length() > 500 ? reason.substring(0, 500) : reason);
            orders.save(o);
        });
    }
}
