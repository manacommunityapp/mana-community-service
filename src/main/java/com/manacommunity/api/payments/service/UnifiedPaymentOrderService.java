package com.manacommunity.api.payments.service;

import com.manacommunity.api.model.CommunitySettings;
import com.manacommunity.api.payments.config.dto.CheckoutOptionsResponse;
import com.manacommunity.api.payments.config.dto.RecordManualPaymentRequest;
import com.manacommunity.api.payments.config.service.PaymentConfigService;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.exception.TransactionLimitExceededException;
import com.manacommunity.api.payments.gateway.ManaPayGatewayService;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.transactioncore.event.GatewayPaymentFailedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Single entry point for all payment order lifecycle operations.
 *
 * <p>All business modules (maintenance, events, sports, food, marketplace,
 * health, amenities, trips) MUST call this service instead of talking directly
 * to Cashfree/Razorpay services. Gateway-specific services remain responsible
 * for constructing the PG request; this service owns the internal record.
 *
 * <p>Financial rules:
 * <ul>
 *   <li>All amounts are BigDecimal — never float or double.</li>
 *   <li>Status changes are validated by {@link PaymentLifecycleStateMachine}.</li>
 *   <li>Idempotency key is UNIQUE — duplicate {@code createOrder} calls return
 *       the existing record without creating a second order.</li>
 *   <li>No record is ever physically deleted.</li>
 * </ul>
 */
@Slf4j
@Service
public class UnifiedPaymentOrderService {

    // Gateways that must never be used as automatic failover targets
    private static final Set<PaymentGateway> NO_FAILOVER_TARGETS =
            Set.of(PaymentGateway.MANUAL, PaymentGateway.MANA_PAY);

    private final PaymentOrderRepository      repository;
    private final PaymentLifecycleStateMachine stateMachine;
    private final ApplicationEventPublisher   eventPublisher;
    private final DomainEventPublisher        domainEventPublisher;
    private final PaymentConfigService        paymentConfigService;
    private final ManaPayGatewayService       manaPayGatewayService;
    private final CommunitySettingsRepository communitySettingsRepo;

    public UnifiedPaymentOrderService(
            PaymentOrderRepository repository,
            PaymentLifecycleStateMachine stateMachine,
            ApplicationEventPublisher eventPublisher,
            DomainEventPublisher domainEventPublisher,
            @Lazy PaymentConfigService paymentConfigService,
            ManaPayGatewayService manaPayGatewayService,
            CommunitySettingsRepository communitySettingsRepo) {
        this.repository             = repository;
        this.stateMachine           = stateMachine;
        this.eventPublisher         = eventPublisher;
        this.domainEventPublisher   = domainEventPublisher;
        this.paymentConfigService   = paymentConfigService;
        this.manaPayGatewayService  = manaPayGatewayService;
        this.communitySettingsRepo  = communitySettingsRepo;
    }

    // ─── Create ─────────────────────────────────────────────────────────────────

    /**
     * Creates a new {@link PaymentOrder} with status {@code INITIATED}.
     *
     * <p>If an order with the same {@code idempotencyKey} already exists it is
     * returned as-is — the caller should check the returned status before
     * re-directing the payer to the PG.
     */
    @Transactional
    public PaymentOrder createOrder(CreatePaymentOrderRequest req) {
        if (req.getGateway() == null) {
            throw new IllegalArgumentException("gateway is required");
        }
        if (req.getCommunityId() == null) {
            if (req.getPayerUserId() == null) {
                throw new IllegalArgumentException("payerUserId is required for personal payment orders");
            }
            if (req.getGateway() == PaymentGateway.MANUAL) {
                throw new IllegalArgumentException("MANUAL payments require a community context");
            }
            paymentConfigService.assertPlatformGatewayAllowed(req.getGateway().name(), req.getReferenceType());
        } else if (req.getGateway() != PaymentGateway.MANUAL) {
            // Community-scoped orders must pass the 3-layer config gate.
            paymentConfigService.assertGatewayAllowed(req.getCommunityId(), req.getGateway().name());
        }

        // Server-side transaction limits and convenience fee (never trust frontend values)
        CheckoutOptionsResponse opts = (req.getCommunityId() != null)
                ? paymentConfigService.getCheckoutOptions(req.getCommunityId())
                : paymentConfigService.getPlatformCheckoutOptions();

        if (opts != null && opts.getMaxTransactionAmount() != null
                && req.getAmount().compareTo(opts.getMaxTransactionAmount()) > 0) {
            throw new TransactionLimitExceededException(
                "Transaction amount " + req.getAmount() +
                " exceeds the maximum allowed " + opts.getMaxTransactionAmount());
        }

        BigDecimal feePercent = (opts != null && opts.getConvenienceFeePercent() != null)
                ? opts.getConvenienceFeePercent() : BigDecimal.ZERO;
        BigDecimal convenienceFee = req.getAmount()
                .multiply(feePercent)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal grossAmount = req.getAmount().add(convenienceFee);

        return repository.findByIdempotencyKey(req.getIdempotencyKey())
            .map(existing -> reopenIfExpired(sameRequest(existing, req)))
            .orElseGet(() -> {
                PaymentOrder order = PaymentOrder.builder()
                    .communityId(req.getCommunityId())
                    .idempotencyKey(req.getIdempotencyKey())
                    .gateway(req.getGateway())
                    .referenceType(req.getReferenceType())
                    .referenceId(req.getReferenceId())
                    .payerUserId(req.getPayerUserId())
                    .amount(req.getAmount())
                    .currency(req.getCurrency() != null ? req.getCurrency() : "INR")
                    .status(PaymentOrderStatus.INITIATED)
                    .refundedAmount(BigDecimal.ZERO)
                    .convenienceFeeAmount(convenienceFee)
                    .grossAmount(grossAmount)
                    .build();
                PaymentOrder saved = repository.save(order);
                log.info("[PaymentOrder] Created id={} key={} gateway={} ref={}/{} fee={} gross={}",
                    saved.getId(), saved.getIdempotencyKey(),
                    saved.getGateway(), saved.getReferenceType(), saved.getReferenceId(),
                    convenienceFee, grossAmount);
                return saved;
            });
    }

    /**
     * Wraps a gateway initiation call with automatic failover.
     * If the primary gateway throws and the community has a fallback configured,
     * the order's gateway is updated and the call is retried once.
     * MANUAL and MANA_PAY are never used as failover targets.
     */
    public PaymentOrder initiateWithFailover(PaymentOrder order,
                                              java.util.function.Function<PaymentOrder, PaymentOrder> initiator) {
        try {
            return initiator.apply(order);
        } catch (RuntimeException primaryEx) {
            log.warn("[PaymentFailover] primary gateway {} failed for order {}: {}",
                order.getGateway(), order.getId(), primaryEx.getMessage());

            String fallback = order.getCommunityId() == null
                    ? null
                    : communitySettingsRepo
                            .findByCommunityId(order.getCommunityId())
                            .map(CommunitySettings::getFallbackGateway)
                            .orElse(null);

            if (fallback == null || fallback.equalsIgnoreCase(order.getGateway().name())) {
                throw primaryEx;
            }

            PaymentGateway fallbackGateway;
            try {
                fallbackGateway = PaymentGateway.valueOf(fallback);
            } catch (IllegalArgumentException e) {
                log.warn("[PaymentFailover] unknown fallback gateway '{}' — aborting", fallback);
                throw primaryEx;
            }

            if (NO_FAILOVER_TARGETS.contains(fallbackGateway)) {
                log.warn("[PaymentFailover] fallback gateway {} is not allowed as failover — aborting", fallbackGateway);
                throw primaryEx;
            }

            log.info("[PaymentFailover] retrying with fallback gateway {} for order {}", fallbackGateway, order.getId());
            order.setGateway(fallbackGateway);
            return initiator.apply(order);
        }
    }

    /** An abandoned order the payer has come back to starts again, with a new order at the gateway. */
    private PaymentOrder reopenIfExpired(PaymentOrder order) {
        if (order.getStatus() != PaymentOrderStatus.EXPIRED) {
            return order;
        }
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.INITIATED);
        log.info("[PaymentOrder] reopening expired id={} previousGatewayOrder={}", order.getId(), order.getGatewayOrderId());
        order.setStatus(PaymentOrderStatus.INITIATED);
        order.setGatewayOrderId(null);
        return repository.save(order);
    }

    /** A repeated key may only return the order it was first used for. */
    private static PaymentOrder sameRequest(PaymentOrder existing, CreatePaymentOrderRequest req) {
        if (!java.util.Objects.equals(existing.getCommunityId(), req.getCommunityId())
                || existing.getReferenceType() != req.getReferenceType()
                || !java.util.Objects.equals(existing.getReferenceId(), req.getReferenceId())
                || !java.util.Objects.equals(existing.getPayerUserId(), req.getPayerUserId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "This idempotency key was used for another payment");
        }
        return existing;
    }

    /** Records that the payer reports having paid; the order stays unpaid until that is confirmed. */
    @Transactional
    public PaymentOrder markAwaitingConfirmation(String idempotencyKey, String reportedPaymentId) {
        PaymentOrder order = findByKeyOrThrow(idempotencyKey);
        if (order.getStatus() == PaymentOrderStatus.INITIATED) {
            order.setStatus(PaymentOrderStatus.PENDING);
        }
        if (order.getStatus() == PaymentOrderStatus.PENDING) {
            order.setGatewayPaymentId(reportedPaymentId);
            return repository.save(order);
        }
        return order;
    }

    // ─── Gateway order ID bind ───────────────────────────────────────────────────

    /**
     * Stores the gateway's own order identifier after the PG call succeeds.
     * Transitions status from INITIATED to PENDING.
     */
    @Transactional
    public PaymentOrder bindGatewayOrder(String idempotencyKey, String gatewayOrderId) {
        PaymentOrder order = findByKeyOrThrow(idempotencyKey);
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.PENDING);
        order.setGatewayOrderId(gatewayOrderId);
        order.setStatus(PaymentOrderStatus.PENDING);
        return repository.save(order);
    }

    /**
     * Records the gateway's own order for this payment and moves it to PENDING. Also stores the
     * gateway actually used, because the order may have failed over to the community's fallback.
     */
    @Transactional
    public PaymentOrder bindGatewayOrder(Long orderId, PaymentGateway gateway, String gatewayOrderId) {
        PaymentOrder order = repository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("PaymentOrder not found: " + orderId));
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.PENDING);
        order.setGateway(gateway);
        order.setGatewayOrderId(gatewayOrderId);
        order.setStatus(PaymentOrderStatus.PENDING);
        return repository.save(order);
    }

    /**
     * Called by the gateway services once they have confirmed a payment themselves (verify or webhook).
     * If a ledger order was raised for that gateway order it is marked paid, which drives the module
     * confirmation and the ledger posting. Returns true when such an order exists, so the caller does
     * not report the same capture a second time.
     */
    @Transactional
    public boolean settleFromGateway(PaymentGateway gateway, String gatewayOrderId, String gatewayPaymentId) {
        Optional<PaymentOrder> found = repository.findByGatewayAndGatewayOrderId(gateway, gatewayOrderId);
        if (found.isEmpty()) return false;
        PaymentOrder order = found.get();
        // A payment can arrive after the order was given up on; the money still has to be booked.
        if (order.getStatus() == PaymentOrderStatus.PENDING || order.getStatus() == PaymentOrderStatus.EXPIRED) {
            markSuccess(order.getIdempotencyKey(), gatewayPaymentId, gatewayOrderId);
        }
        return true;
    }

    // ─── Success ─────────────────────────────────────────────────────────────────

    /**
     * Marks the order as {@code SUCCESS} after the gateway confirms capture.
     * Called from webhook handlers — never from the frontend.
     */
    @Transactional
    public PaymentOrder markSuccess(String idempotencyKey,
                                    String gatewayPaymentId,
                                    String gatewayOrderId) {
        PaymentOrder order = findByKeyOrThrow(idempotencyKey);
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.SUCCESS);
        order.setGatewayPaymentId(gatewayPaymentId);
        if (gatewayOrderId != null && order.getGatewayOrderId() == null) {
            order.setGatewayOrderId(gatewayOrderId);
        }
        order.setStatus(PaymentOrderStatus.SUCCESS);
        order.setWebhookReceivedAt(OffsetDateTime.now());
        PaymentOrder saved = repository.save(order);
        log.info("[PaymentOrder] SUCCESS id={} paymentId={}", saved.getId(), gatewayPaymentId);
        publishPaymentCapturedEvent(saved);
        return saved;
    }

    /**
     * Variant that looks up by gateway + gatewayOrderId when the idempotency key
     * is not available (e.g. some legacy webhook payloads).
     */
    @Transactional
    public PaymentOrder markSuccessByGatewayOrder(PaymentGateway gateway,
                                                   String gatewayOrderId,
                                                   String gatewayPaymentId) {
        PaymentOrder order = repository.findByGatewayAndGatewayOrderId(gateway, gatewayOrderId)
            .orElseThrow(() -> new IllegalArgumentException(
                "No PaymentOrder found for " + gateway + " orderId=" + gatewayOrderId));
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.SUCCESS);
        order.setGatewayPaymentId(gatewayPaymentId);
        order.setStatus(PaymentOrderStatus.SUCCESS);
        order.setWebhookReceivedAt(OffsetDateTime.now());
        PaymentOrder saved = repository.save(order);
        log.info("[PaymentOrder] SUCCESS (by gateway order) id={} paymentId={}", saved.getId(), gatewayPaymentId);
        publishPaymentCapturedEvent(saved);
        return saved;
    }

    private void publishPaymentCapturedEvent(PaymentOrder saved) {
        GatewayPaymentCapturedEvent.Gateway mappedGateway;
        try {
            mappedGateway = GatewayPaymentCapturedEvent.Gateway.valueOf(saved.getGateway().name());
        } catch (Exception e) {
            mappedGateway = GatewayPaymentCapturedEvent.Gateway.MANUAL;
        }
        String description = saved.getGateway() + " payment for " + saved.getReferenceType() + " #" + saved.getReferenceId();
        GatewayPaymentCapturedEvent captured = new GatewayPaymentCapturedEvent(
                mappedGateway,
                saved.getGatewayOrderId(),
                saved.getGatewayPaymentId(),
                saved.getAmount(),
                saved.getCurrency(),
                description,
                saved.getId());
        eventPublisher.publishEvent(captured);
        domainEventPublisher.publish("PAYMENT_ORDER", String.valueOf(saved.getId()),
                "GatewayPaymentCaptured", captured, saved.getCommunityId());
    }

    // ─── Failure ─────────────────────────────────────────────────────────────────

    @Transactional
    public PaymentOrder markFailed(String idempotencyKey, String failureReason) {
        PaymentOrder order = findByKeyOrThrow(idempotencyKey);
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.FAILED);
        order.setStatus(PaymentOrderStatus.FAILED);
        order.setFailureReason(failureReason);
        order.setWebhookReceivedAt(OffsetDateTime.now());
        PaymentOrder saved = repository.save(order);
        log.warn("[PaymentOrder] FAILED id={} reason={}", saved.getId(), failureReason);
        eventPublisher.publishEvent(new GatewayPaymentFailedEvent(
                saved.getId(), saved.getReferenceType(), saved.getReferenceId(),
                saved.getCommunityId(), failureReason));
        domainEventPublisher.publish("PAYMENT_ORDER", String.valueOf(saved.getId()),
                "GatewayPaymentFailed", new GatewayPaymentFailedEvent(
                        saved.getId(), saved.getReferenceType(), saved.getReferenceId(),
                        saved.getCommunityId(), failureReason),
                saved.getCommunityId());
        return saved;
    }

    @Transactional
    public PaymentOrder markExpired(String idempotencyKey) {
        PaymentOrder order = findByKeyOrThrow(idempotencyKey);
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.EXPIRED);
        order.setStatus(PaymentOrderStatus.EXPIRED);
        return repository.save(order);
    }

    // ─── Refund ──────────────────────────────────────────────────────────────────

    @Transactional
    public PaymentOrder initiateRefund(Long orderId, BigDecimal refundAmount) {
        PaymentOrder order = repository.findById(orderId)
            .orElseThrow(() -> new IllegalArgumentException("PaymentOrder not found: " + orderId));
        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.REFUND_PENDING);
        if (refundAmount.compareTo(order.getAmount()) > 0) {
            throw new IllegalArgumentException("Refund amount exceeds order amount");
        }
        order.setStatus(PaymentOrderStatus.REFUND_PENDING);
        order.setPendingRefundAmount(refundAmount);
        order.setRefundRequestedAt(null);
        order.setRefundError(null);
        log.info("[PaymentOrder] REFUND_PENDING id={} amount={}", orderId, refundAmount);
        PaymentOrder saved = repository.save(order);
        // Sent to the provider by RefundDispatcher once this transaction commits, so a cancellation
        // that rolls back never leaves a refund already paid out.
        eventPublisher.publishEvent(new RefundRequestedEvent(saved.getId()));
        return saved;
    }

    /** Raised when a refund is started; handled after commit by {@link RefundDispatcher}. */
    public record RefundRequestedEvent(Long orderId) {}

    /**
     * The provider confirmed a refund (Cashfree refund webhook). Completes the ledger order once.
     * @return true when the order was waiting for this refund and is now refunded
     */
    @Transactional
    public boolean completeGatewayRefund(PaymentGateway gateway, String gatewayOrderId, BigDecimal confirmedAmount) {
        Optional<PaymentOrder> found = repository.findByGatewayAndGatewayOrderId(gateway, gatewayOrderId);
        if (found.isEmpty() || found.get().getStatus() != PaymentOrderStatus.REFUND_PENDING) return false;
        PaymentOrder order = found.get();
        BigDecimal amount = order.getPendingRefundAmount() != null ? order.getPendingRefundAmount() : confirmedAmount;
        if (amount == null || amount.signum() <= 0) amount = order.getAmount();
        PaymentOrder done = markRefunded(order.getId(), amount);
        done.setPendingRefundAmount(null);
        repository.save(done);
        return true;
    }

    @Transactional
    public PaymentOrder markRefunded(Long orderId, BigDecimal refundedAmount) {
        PaymentOrder order = repository.findById(orderId)
            .orElseThrow(() -> new IllegalArgumentException("PaymentOrder not found: " + orderId));
        BigDecimal totalRefunded = order.getRefundedAmount().add(refundedAmount);
        if (totalRefunded.compareTo(order.getAmount()) > 0) {
            throw new IllegalArgumentException("Total refunded amount would exceed order amount");
        }

        // For ManaPay, credit the wallet back before recording the refund status
        if (order.getGateway() == PaymentGateway.MANA_PAY && order.getGatewayOrderId() != null) {
            manaPayGatewayService.refundPayment(
                order.getGatewayOrderId(), order.getPayerUserId(), refundedAmount, "Refund orderId=" + orderId);
        }

        order.setRefundedAmount(totalRefunded);
        PaymentOrderStatus next = totalRefunded.compareTo(order.getAmount()) == 0
            ? PaymentOrderStatus.REFUNDED
            : PaymentOrderStatus.PARTIALLY_REFUNDED;
        stateMachine.assertTransition(order.getStatus(), next);
        order.setStatus(next);
        log.info("[PaymentOrder] {} id={} refundedTotal={}", next, orderId, totalRefunded);
        PaymentOrder saved = repository.save(order);
        // Lets the appointment or booking this paid for show the money as returned.
        eventPublisher.publishEvent(new PaymentOrderRefundedEvent(saved.getId(), next == PaymentOrderStatus.REFUNDED));
        return saved;
    }

    /** Raised when the money of a refund is back with the payer; handled in the same transaction. */
    public record PaymentOrderRefundedEvent(Long orderId, boolean fullyRefunded) {}

    // ─── Ledger / receipt binding ────────────────────────────────────────────────

    @Transactional
    public void bindLedgerEntry(Long orderId, Long ledgerEntryId, String receiptNumber) {
        repository.findById(orderId).ifPresent(order -> {
            order.setLedgerEntryId(ledgerEntryId);
            order.setReceiptNumber(receiptNumber);
            repository.save(order);
        });
    }

    // ─── ManaPay (wallet) payment ────────────────────────────────────────────────

    /**
     * Initiates a ManaPay wallet payment for an existing order in INITIATED state.
     *
     * <p>ManaPay is synchronous — wallet debit happens immediately. If the debit
     * succeeds the order is set to SUCCESS and GatewayPaymentCapturedEvent is
     * published so ModulePaymentConfirmationListener updates the module entity.
     *
     * <p>Financial rule: amount comes from the stored PaymentOrder — never from
     * the caller. The order must already exist (created via createOrder).
     *
     * @throws InsufficientWalletBalanceException (402) if wallet balance insufficient
     */
    @Transactional
    public PaymentOrder initiateManaPayOrder(Long orderId) {
        PaymentOrder order = repository.findById(orderId)
            .orElseThrow(() -> new IllegalArgumentException("PaymentOrder not found: " + orderId));

        if (order.getGateway() != PaymentGateway.MANA_PAY) {
            throw new IllegalArgumentException(
                "Order " + orderId + " is not a MANA_PAY order (gateway=" + order.getGateway() + ")");
        }

        stateMachine.assertTransition(order.getStatus(), PaymentOrderStatus.PENDING);
        order.setStatus(PaymentOrderStatus.PENDING);

        String description = "ManaPay: " + order.getReferenceType() + " #" + order.getReferenceId();
        String manaRef = manaPayGatewayService.initiatePayment(
            order.getPayerUserId(), order.getCommunityId(), order.getAmount(), description);

        order.setGatewayOrderId(manaRef);

        boolean verified = manaPayGatewayService.verifyPayment(manaRef);
        if (verified) {
            stateMachine.assertTransition(PaymentOrderStatus.PENDING, PaymentOrderStatus.SUCCESS);
            order.setStatus(PaymentOrderStatus.SUCCESS);
            order.setGatewayPaymentId(manaRef);
            order.setWebhookReceivedAt(OffsetDateTime.now());
            PaymentOrder saved = repository.save(order);
            log.info("[ManaPay] SUCCESS orderId={} ref={}", orderId, manaRef);

            GatewayPaymentCapturedEvent manaPayCaptured = new GatewayPaymentCapturedEvent(
                GatewayPaymentCapturedEvent.Gateway.MANA_PAY,
                manaRef, manaRef, order.getAmount(), order.getCurrency(), description, saved.getId());
            eventPublisher.publishEvent(manaPayCaptured);
            domainEventPublisher.publish("PAYMENT_ORDER", String.valueOf(saved.getId()),
                    "GatewayPaymentCaptured", manaPayCaptured, order.getCommunityId());

            return saved;
        } else {
            stateMachine.assertTransition(PaymentOrderStatus.PENDING, PaymentOrderStatus.FAILED);
            order.setStatus(PaymentOrderStatus.FAILED);
            order.setFailureReason("ManaPay wallet debit verification failed");
            order.setWebhookReceivedAt(OffsetDateTime.now());
            log.warn("[ManaPay] FAILED orderId={} ref={}", orderId, manaRef);
            return repository.save(order);
        }
    }

    // ─── Manual payment ───────────────────────────────────────────────────────────

    /**
     * Records an offline payment (cash/cheque/UPI) made directly to the community.
     * Creates a PaymentOrder with gateway=MANUAL and status=SUCCESS immediately,
     * then fires GatewayPaymentCapturedEvent so ModulePaymentConfirmationListener
     * updates the originating module entity.
     *
     * <p>Financial rule: amount is taken from the request but must be validated
     * against the expected amount of the referenced entity by the caller service.
     */
    @Transactional
    public PaymentOrder recordManualPayment(RecordManualPaymentRequest req, Long adminUserId) {
        String idempotencyKey = "MANUAL-" + req.getReferenceType()
            + "-" + req.getReferenceId() + "-" + UUID.randomUUID();

        String receiptNumber = "RCPT-MNL-" + System.currentTimeMillis();

        PaymentOrder order = PaymentOrder.builder()
            .communityId(req.getCommunityId())
            .idempotencyKey(idempotencyKey)
            .gateway(PaymentGateway.MANUAL)
            .referenceType(req.getReferenceType())
            .referenceId(req.getReferenceId())
            // If the caller supplied the resident's userId, use it; otherwise fall back to the
            // admin who is recording the payment so the row is never null.
            .payerUserId(req.getPayerUserId() != null ? req.getPayerUserId() : adminUserId)
            .amount(req.getAmount())
            .currency("INR")
            .status(PaymentOrderStatus.SUCCESS)
            .refundedAmount(BigDecimal.ZERO)
            .receiptNumber(receiptNumber)
            .webhookReceivedAt(OffsetDateTime.now())
            .build();

        PaymentOrder saved = repository.save(order);
        log.info("[PaymentOrder] MANUAL recorded id={} ref={}/{} by adminId={} mode={}",
            saved.getId(), req.getReferenceType(), req.getReferenceId(),
            adminUserId, req.getPaymentMode());

        // Fire event so ModulePaymentConfirmationListener marks the module entity PAID
        GatewayPaymentCapturedEvent manualCaptured = new GatewayPaymentCapturedEvent(
            GatewayPaymentCapturedEvent.Gateway.MANUAL,
            idempotencyKey, receiptNumber, req.getAmount(), "INR",
            "Manual payment: " + req.getPaymentMode()
                + (req.getReferenceNumber() != null ? " ref=" + req.getReferenceNumber() : ""),
            saved.getId());
        eventPublisher.publishEvent(manualCaptured);
        domainEventPublisher.publish("PAYMENT_ORDER", String.valueOf(saved.getId()),
                "GatewayPaymentCaptured", manualCaptured, req.getCommunityId());

        return saved;
    }

    // ─── Query ───────────────────────────────────────────────────────────────────

    public Optional<PaymentOrder> findByIdempotencyKey(String key) {
        return repository.findByIdempotencyKey(key);
    }

    public Optional<PaymentOrder> findByGatewayAndGatewayOrderId(PaymentGateway gateway,
                                                                   String gatewayOrderId) {
        return repository.findByGatewayAndGatewayOrderId(gateway, gatewayOrderId);
    }

    // ─── Internal ────────────────────────────────────────────────────────────────

    private PaymentOrder findByKeyOrThrow(String idempotencyKey) {
        return repository.findByIdempotencyKey(idempotencyKey)
            .orElseThrow(() -> new IllegalArgumentException(
                "No PaymentOrder found for idempotencyKey=" + idempotencyKey));
    }
}
