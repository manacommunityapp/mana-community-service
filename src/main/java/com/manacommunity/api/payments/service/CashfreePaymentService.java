package com.manacommunity.api.payments.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStrategy;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.dto.CashfreeCreateOrderRequest;
import com.manacommunity.api.payments.dto.CashfreeOrderResponse;
import com.manacommunity.api.payments.dto.CashfreeAdminSummaryResponse;
import com.manacommunity.api.payments.dto.CashfreeRefundRequest;
import com.manacommunity.api.payments.entity.CashfreeOrder;
import com.manacommunity.api.payments.exception.PaymentGatewayException;
import com.manacommunity.api.payments.exception.PaymentVerificationException;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.service.PaymentAmountResolver;
import com.manacommunity.api.market.bazaar.listener.MarketBazaarPaymentListener.CashfreePaymentSucceededEvent;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.mobility.model.MobilityTrip;
import com.manacommunity.api.mobility.repository.MobilityTripRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Central payment service for all Cashfree PG interactions.
 *
 * <p>This service is the ONLY place that talks to the Cashfree REST API.
 * Business modules (sports, events, venue booking, marketplace) call this
 * service — never Cashfree directly.
 *
 * <p>Key design principles:
 * <ul>
 *   <li>The frontend NEVER determines payment success — the backend re-queries
 *       Cashfree's order-payments API before marking an order as PAID.</li>
 *   <li>Amounts are stored in INR rupees (BigDecimal 12,2).</li>
 *   <li>Cashfree secret key and webhook secret are never exposed outside
 *       this service.</li>
 *   <li>Webhook processing is idempotent via {@code webhook_event_id}.</li>
 *   <li>@ConditionalOnProperty keeps this bean absent when disabled.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.cashfree.enabled", havingValue = "true")
public class CashfreePaymentService {

    private final CashfreeOrderRepository          orderRepository;
    private final CashfreeProperties               properties;
    @Qualifier("cashfreeRestTemplate")
    private final RestTemplate                     restTemplate;
    private final AuditService                     auditService;
    private final SportsEventRegistrationRepository regRepository;
    private final MobilityTripRepository mobilityTripRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final DomainEventPublisher domainEventPublisher;
    private final org.springframework.beans.factory.ObjectProvider<com.manacommunity.api.groupbuying.service.GroupBuyPaymentConfirmationService> groupBuyPaymentConfirmationService;
    private final com.manacommunity.api.commerce.core.repository.CommerceOrderRepository commerceOrderRepository;
    private final PaymentAmountResolver            amountResolver;

    @org.springframework.beans.factory.annotation.Value("${app.launch.gateway-refunds-enabled:true}")
    private boolean gatewayRefundsEnabled = true;

    @Lazy @Autowired private UnifiedNotificationService notificationService;

    /** The ledger order a checkout was raised from, when there is one. */
    @Lazy @Autowired(required = false)
    private com.manacommunity.api.payments.service.UnifiedPaymentOrderService unifiedOrders;

    @Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsMessagePublisher sqsMessagePublisher;

    @Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsProperties sqsProperties;

    @Autowired(required = false)
    private com.manacommunity.api.payments.sqs.PaymentEventsSqsHandler paymentEventsSqsHandler;

    @Autowired(required = false)
    private com.manacommunity.api.mobility.service.MobilityPaymentCallbackService mobilityPaymentCallbackService;

    @Autowired(required = false)
    private com.manacommunity.api.serviceplatform.interiors.service.InteriorPaymentCallbackService interiorPaymentCallbackService;

    /** Returns a checkout order only to its payer, including its session credentials. */
    @Transactional(readOnly = true)
    public CashfreeOrderResponse getUserOrder(String manaOrderId, AppUser user) {
        CashfreeOrder order = orderRepository.findByManaOrderId(manaOrderId)
                .filter(candidate -> candidate.getUser() != null && candidate.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Payment order", "manaOrderId", manaOrderId));
        return toResponse(order, true);
    }
    // ─── Order Creation ──────────────────────────────────────────────────────

    /**
     * Creates a Cashfree order and persists an internal {@link CashfreeOrder} row.
     *
     * <p>The internal record is saved BEFORE calling Cashfree so there is always
     * an audit trail. If the gateway call fails the record status stays "CREATED"
     * and can be retried.
     *
     * <p>The payable amount is derived server-side from {@code (referenceType,
     * referenceId)} by {@link PaymentAmountResolver}. {@code req.getAmount()} is
     * advisory only and is never used to price the gateway order (except for the one
     * documented client-priced reference type, which the resolver logs loudly) — a
     * patched client sending {@code amount: 1} for a ₹12,000 order would otherwise
     * have ₹1 collected.
     */
    @Transactional
    public CashfreeOrderResponse createOrder(
            CashfreeCreateOrderRequest req, AppUser user, Community community) {

        validateMobilityReference(req, user, community);
        validateGroupBuyOrderReference(req, user, community);

        String manaOrderId = "MANA-" + System.currentTimeMillis() + "-" + user.getId();

        // Server-side price authority. Throws rather than falling back to req.getAmount().
        PaymentAmountResolver.ResolvedAmount resolved = amountResolver.resolve(
                req.getReferenceType(),
                req.getReferenceId(),
                community != null ? community.getId() : null,
                user.getId(),
                req.getAmount());
        BigDecimal payableAmount = resolved.amount();

        // Persist the local record first.
        CashfreeOrder entity = CashfreeOrder.builder()
                .manaOrderId(manaOrderId)
                .amount(payableAmount)
                .currency(properties.getCurrency())
                .status("CREATED")
                .referenceType(req.getReferenceType())
                .referenceId(req.getReferenceId())
                .description(req.getDescription())
                .user(user)
                .community(community)
                .build();
        CashfreeOrder saved = orderRepository.save(entity);

        // Build Cashfree order-creation payload.
        Map<String, Object> customerDetails = new HashMap<>();
        customerDetails.put("customer_id", "mana_user_" + user.getId());
        customerDetails.put("customer_name", user.getFullName() != null ? user.getFullName() : user.getName());
        customerDetails.put("customer_email", user.getEmail());
        customerDetails.put("customer_phone",
                req.getCustomerPhone() != null ? req.getCustomerPhone() : "9999999999");

        Map<String, Object> orderMeta = new HashMap<>();
        orderMeta.put("return_url",
                "mana://payment/return?order_id=" + manaOrderId);
        addNotifyUrl(orderMeta);

        Map<String, Object> body = new HashMap<>();
        body.put("order_id", manaOrderId);
        body.put("order_amount", payableAmount);
        body.put("order_currency", properties.getCurrency());
        body.put("customer_details", customerDetails);
        body.put("order_meta", orderMeta);
        if (req.getDescription() != null) {
            body.put("order_note", req.getDescription());
        }

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                    properties.getBaseUrl() + "/orders",
                    HttpMethod.POST,
                    new HttpEntity<>(body, buildHeaders()),
                    Map.class
            );

            Map<?, ?> responseBody = response.getBody();
            if (responseBody == null) {
                throw new PaymentGatewayException("Empty response from Cashfree.");
            }

            Object cfOrderIdRaw        = responseBody.get("cf_order_id");
            Object paymentSessionIdRaw = responseBody.get("payment_session_id");
            String cfOrderId        = cfOrderIdRaw        != null ? String.valueOf(cfOrderIdRaw)        : "";
            String paymentSessionId = paymentSessionIdRaw != null ? String.valueOf(paymentSessionIdRaw) : "";

            saved.setCfOrderId(cfOrderId);
            saved.setPaymentSessionId(paymentSessionId);
            saved = orderRepository.save(saved);

            auditService.record(AuditAction.PAYMENT_ORDER_CREATED, AuditModule.PAYMENT,
                    "CashfreeOrder", String.valueOf(saved.getId()));

            log.info("Cashfree order created: manaOrderId={} cfOrderId={} amount=₹{} (serverDerived={}) "
                            + "userId={} ref={}:{}",
                    manaOrderId, cfOrderId, payableAmount, resolved.serverDerived(), user.getId(),
                    req.getReferenceType(), req.getReferenceId());

            return toResponse(saved, true);

        } catch (RestClientException e) {
            log.error("Failed to create Cashfree order for userId={} ref={}:{}: {}",
                    user.getId(), req.getReferenceType(), req.getReferenceId(), e.getMessage(), e);
            throw new PaymentGatewayException("Payment gateway error. Please try again.", e);
        }
    }

    /**
     * Opens a Cashfree order for a ledger order that has already been priced by the server.
     * What is charged is the ledger order's gross amount (price plus any convenience fee); the
     * caller never supplies it. The local record is saved first so there is always an audit trail.
     */
    @Transactional
    public CashfreeOrderResponse createForLedgerOrder(
            com.manacommunity.api.payments.entity.PaymentOrder ledger, AppUser user, Community community,
            String customerPhone) {
        BigDecimal payable = ledger.getGrossAmount() != null ? ledger.getGrossAmount() : ledger.getAmount();
        String manaOrderId = "MANA-P" + ledger.getId() + "-" + System.currentTimeMillis();

        CashfreeOrder saved = orderRepository.save(CashfreeOrder.builder()
                .manaOrderId(manaOrderId)
                .amount(payable)
                .currency(properties.getCurrency())
                .status("CREATED")
                .referenceType(ledger.getReferenceType().name())
                .referenceId(ledger.getReferenceId())
                .description(ledger.getReferenceType() + " #" + ledger.getReferenceId())
                .user(user)
                .community(community)
                .build());

        Map<String, Object> customerDetails = new HashMap<>();
        customerDetails.put("customer_id", "mana_user_" + user.getId());
        customerDetails.put("customer_name", user.getFullName() != null ? user.getFullName() : user.getName());
        customerDetails.put("customer_email", user.getEmail());
        customerDetails.put("customer_phone", customerPhone != null && customerPhone.matches("^[0-9]{10}$")
                ? customerPhone : "9999999999");

        Map<String, Object> orderMeta = new HashMap<>();
        orderMeta.put("return_url", "mana://payment/return?order_id=" + manaOrderId);
        addNotifyUrl(orderMeta);

        Map<String, Object> body = new HashMap<>();
        body.put("order_id", manaOrderId);
        body.put("order_amount", payable);
        body.put("order_currency", properties.getCurrency());
        body.put("customer_details", customerDetails);
        body.put("order_meta", orderMeta);
        body.put("order_note", saved.getDescription());

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                    properties.getBaseUrl() + "/orders", HttpMethod.POST,
                    new HttpEntity<>(body, buildHeaders()), Map.class);
            Map<?, ?> responseBody = response.getBody();
            if (responseBody == null || responseBody.get("payment_session_id") == null) {
                throw new PaymentGatewayException("Empty response from Cashfree.");
            }
            saved.setCfOrderId(String.valueOf(responseBody.get("cf_order_id")));
            saved.setPaymentSessionId(String.valueOf(responseBody.get("payment_session_id")));
            saved = orderRepository.save(saved);
            auditService.record(AuditAction.PAYMENT_ORDER_CREATED, AuditModule.PAYMENT,
                    "CashfreeOrder", String.valueOf(saved.getId()));
            log.info("Cashfree order created for ledger order {}: manaOrderId={} amount=₹{}",
                    ledger.getId(), manaOrderId, payable);
            return toResponse(saved, true);
        } catch (RestClientException e) {
            log.error("Failed to create Cashfree order for ledger order {}: {}", ledger.getId(), e.getMessage(), e);
            throw new PaymentGatewayException("Payment gateway error. Please try again.", e);
        }
    }

    private void addNotifyUrl(Map<String, Object> orderMeta) {
        String url = properties.getNotifyUrl();
        if (url != null && !url.isBlank()) orderMeta.put("notify_url", url.trim());
    }

    private void validateMobilityReference(CashfreeCreateOrderRequest req, AppUser user, Community community) {
        if (!"MOBILITY_TRIP".equalsIgnoreCase(req.getReferenceType())) return;
        MobilityTrip trip = mobilityTripRepository.findById(req.getReferenceId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mobility trip not found"));
        if (trip.getPassenger() == null || !trip.getPassenger().getId().equals(user.getId())
                || trip.getCommunity() == null || !trip.getCommunity().getId().equals(community.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Mobility trip is outside your account");
        }
        if (trip.getQuotedTotal() == null || req.getAmount().compareTo(trip.getQuotedTotal()) != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment amount does not match the mobility fare");
        }
        if (trip.getStatus() == com.manacommunity.api.mobility.model.MobilityTripStatus.CANCELLED
                || trip.getStatus() == com.manacommunity.api.mobility.model.MobilityTripStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mobility trip is no longer payable");
        }
    }

    private void validateGroupBuyOrderReference(CashfreeCreateOrderRequest req, AppUser user, Community community) {
        if (!"GROUP_BUY_ORDER".equalsIgnoreCase(req.getReferenceType())) return;
        com.manacommunity.api.commerce.core.model.CommerceOrder co = commerceOrderRepository.findById(req.getReferenceId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Group buy commerce order not found"));
        if (co.getBuyer() == null || !co.getBuyer().getId().equals(user.getId())
                || co.getCommunity() == null || !co.getCommunity().getId().equals(community.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Group buy order belongs to another resident or community");
        }
        if (co.getTotalAmount() == null || req.getAmount().compareTo(co.getTotalAmount()) != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment amount (" + req.getAmount() + ") does not match group buy total (" + co.getTotalAmount() + ")");
        }
        if (co.getStatus() == com.manacommunity.api.commerce.core.model.CommerceOrderStatus.CANCELLED
                || co.getStatus() == com.manacommunity.api.commerce.core.model.CommerceOrderStatus.COMPLETED
                || co.getStatus() == com.manacommunity.api.commerce.core.model.CommerceOrderStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Group buy order is already " + co.getStatus());
        }
    }

    // ─── Payment Verification ────────────────────────────────────────────────

    /**
     * Verifies the payment status by re-querying Cashfree's payments API.
     *
     * <p>This method is idempotent: if the order is already PAID it returns
     * the current state without re-processing.
     *
     * <p>Never trust the mobile SDK's onVerify orderId alone — always re-query
     * Cashfree to confirm the authoritative status.
     */
    @Transactional
    public CashfreeOrderResponse verifyPayment(String manaOrderId) {
        CashfreeOrder order = orderRepository.findByManaOrderId(manaOrderId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment order", "manaOrderId", manaOrderId));

        if ("PAID".equals(order.getStatus())) {
            log.info("Duplicate verify for already-PAID order: {}", manaOrderId);
            return toResponse(order, false);
        }

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                    properties.getBaseUrl() + "/orders/" + manaOrderId + "/payments",
                    HttpMethod.GET,
                    new HttpEntity<>(buildHeaders()),
                    Map.class
            );

            Map<?, ?> body = response.getBody();
            if (body == null) {
                throw new PaymentVerificationException("Empty verification response from Cashfree.");
            }

            // Cashfree returns an array; the payment_status field shows SUCCESS/FAILED/PENDING.
            String paymentStatus  = extractPaymentStatus(body);
            String cfPaymentId    = extractPaymentId(body);
            String paymentMethod  = extractPaymentMethod(body);

            if ("SUCCESS".equals(paymentStatus)) {
                String prev = order.getStatus();
                order.setCfPaymentId(cfPaymentId);
                order.setPaymentMethod(paymentMethod);
                order.setStatus("PAID");
                order.setPaidAt(LocalDateTime.now());
                orderRepository.save(order);
                dispatchBusinessConfirmation(order);
                if (unifiedOrders != null) {
                    unifiedOrders.settleFromGateway(
                            com.manacommunity.api.payments.model.PaymentGateway.CASHFREE, manaOrderId, cfPaymentId);
                }
                auditService.record(AuditAction.PAYMENT_COMPLETED, AuditModule.PAYMENT,
                        "CashfreeOrder", String.valueOf(order.getId()), prev, "PAID");
                log.info("Payment verified PAID: manaOrderId={} cfPaymentId={} amount=₹{}",
                        manaOrderId, cfPaymentId, order.getAmount());
                return toResponse(order, false);

            } else if ("FAILED".equals(paymentStatus)) {
                order.setStatus("FAILED");
                order.setFailureReason("Payment failed at gateway.");
                orderRepository.save(order);
                throw new PaymentVerificationException("Payment failed. Please try again.");

            } else {
                // PENDING or unknown — return current status.
                return toResponse(order, false);
            }

        } catch (RestClientException e) {
            log.error("Failed to verify Cashfree order {}: {}", manaOrderId, e.getMessage(), e);
            throw new PaymentGatewayException("Verification request failed. Please contact support.", e);
        }
    }

    // ─── Webhook Processing ──────────────────────────────────────────────────

    /**
     * Processes an incoming Cashfree webhook event.
     *
     * <p>Authenticity is enforced by HMAC-SHA256 verification of
     * {@code x-webhook-signature} against (timestamp + rawBody).
     * Processing is idempotent via webhook_event_id.
     */
    @Transactional
    public void processWebhook(String payload, String signature, String timestamp) {
        auditService.record(AuditAction.PAYMENT_WEBHOOK_RECEIVED,
                AuditModule.PAYMENT, "CashfreeWebhook", "incoming");

        if (!verifyWebhookSignature(payload, signature, timestamp)) {
            log.warn("SECURITY: Cashfree webhook rejected — signature mismatch");
            throw new PaymentVerificationException("Webhook signature verification failed");
        }

        processVerifiedWebhookPayload(payload);
    }

    /** Retries an inbox payload after its signature was verified on initial receipt. */
    @Transactional
    public void processPreviouslyVerifiedWebhook(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("Webhook payload is required");
        }
        processVerifiedWebhookPayload(payload);
    }

    private void processVerifiedWebhookPayload(String payload) {
        JSONObject event     = new JSONObject(payload);
        String eventType     = event.optString("type", "");
        // Cashfree uses the event's cf_payment_id or order_id as a deduplication key.
        String eventId       = event.optString("event_time", "") + "_" + eventType
                             + "_" + (event.optJSONObject("data") != null
                               ? extractEventDedupeKey(event) : eventType);

        if (!eventId.isBlank() && orderRepository.existsByWebhookEventId(eventId)) {
            log.info("Skipping duplicate Cashfree webhook eventId={}", eventId);
            return;
        }

        log.info("Processing Cashfree webhook: type={}", eventType);

        switch (eventType) {
            case "PAYMENT_SUCCESS", "PAYMENT_SUCCESS_WEBHOOK" -> handlePaymentSuccess(event, eventId);
            case "PAYMENT_FAILED", "PAYMENT_FAILED_WEBHOOK" -> handlePaymentFailed(event, eventId);
            case "PAYMENT_USER_DROPPED", "PAYMENT_USER_DROPPED_WEBHOOK" -> handlePaymentDropped(event, eventId);
            case "REFUND_STATUS_WEBHOOK" -> handleRefund(event, eventId);
            default -> log.debug("Unhandled Cashfree webhook type: {}", eventType);
        }
    }

    private void handlePaymentSuccess(JSONObject event, String eventId) {
        JSONObject data     = event.optJSONObject("data");
        if (data == null) return;
        JSONObject orderObj = data.optJSONObject("order");
        JSONObject payObj   = data.optJSONObject("payment");
        if (orderObj == null || payObj == null) return;

        String manaOrderId  = orderObj.optString("order_id");
        String cfPaymentId  = payObj.optString("cf_payment_id", payObj.optString("bank_reference", ""));
        String paymentMethod = payObj.optString("payment_group", "");

        BigDecimal webhookAmount = payObj.optBigDecimal("payment_amount",
                orderObj.optBigDecimal("order_amount", null));

        orderRepository.findByManaOrderId(manaOrderId).ifPresentOrElse(order -> {
            if (webhookAmount != null && order.getAmount() != null
                    && webhookAmount.compareTo(order.getAmount()) != 0) {
                log.error("Cashfree webhook amount mismatch for {}: expected={}, got={}",
                        manaOrderId, order.getAmount(), webhookAmount);
                auditService.record(AuditAction.PAYMENT_WEBHOOK_PROCESSED, AuditModule.PAYMENT,
                        "CashfreeOrder", String.valueOf(order.getId()),
                        order.getStatus(), "AMOUNT_MISMATCH:" + webhookAmount);
                return;
            }
            if (!"PAID".equals(order.getStatus())) {
                String prev = order.getStatus();
                order.setCfPaymentId(cfPaymentId);
                order.setPaymentMethod(paymentMethod);
                order.setStatus("PAID");
                order.setPaidAt(LocalDateTime.now());
                order.setWebhookEventId(eventId);
                orderRepository.save(order);
                auditService.record(AuditAction.PAYMENT_WEBHOOK_PROCESSED, AuditModule.PAYMENT,
                        "CashfreeOrder", String.valueOf(order.getId()), prev, "PAID");
                log.info("Webhook PAYMENT_SUCCESS: order {} PAID via cfPaymentId={}", manaOrderId, cfPaymentId);

                // A checkout raised from a ledger order is reported through that order, once.
                boolean ledgerSettled = unifiedOrders != null && unifiedOrders.settleFromGateway(
                        com.manacommunity.api.payments.model.PaymentGateway.CASHFREE, manaOrderId, cfPaymentId);
                if (!ledgerSettled) {
                    GatewayPaymentCapturedEvent cashfreeCaptured = new GatewayPaymentCapturedEvent(
                            GatewayPaymentCapturedEvent.Gateway.CASHFREE,
                            manaOrderId, cfPaymentId, order.getAmount(), "INR",
                            "Cashfree payment captured: " + manaOrderId, order.getId());
                    eventPublisher.publishEvent(cashfreeCaptured);
                    domainEventPublisher.publish("PAYMENT_ORDER", String.valueOf(order.getId()),
                            "GatewayPaymentCaptured", cashfreeCaptured,
                            order.getCommunity() != null ? order.getCommunity().getId() : null);
                }

                // Wire to business workflows & notify the payer asynchronously via SQS after commit.
                enqueueBusinessConfirmation(order);
                enqueuePaymentNotification(order, true);
            }
        }, () -> log.warn("Webhook PAYMENT_SUCCESS: no local order for manaOrderId={}", manaOrderId));
    }

    private void handlePaymentFailed(JSONObject event, String eventId) {
        JSONObject data    = event.optJSONObject("data");
        if (data == null) return;
        JSONObject orderObj = data.optJSONObject("order");
        JSONObject errObj   = data.optJSONObject("error_details");
        if (orderObj == null) return;

        String manaOrderId = orderObj.optString("order_id");
        String errorDesc   = errObj != null
                           ? errObj.optString("error_description", "Payment failed")
                           : "Payment failed";

        orderRepository.findByManaOrderId(manaOrderId).ifPresent(order -> {
            if ("CREATED".equals(order.getStatus()) || "PENDING".equals(order.getStatus())) {
                order.setStatus("FAILED");
                order.setFailureReason(errorDesc);
                order.setWebhookEventId(eventId);
                orderRepository.save(order);
                log.info("Webhook PAYMENT_FAILED: order {} FAILED: {}", manaOrderId, errorDesc);
                enqueuePaymentNotification(order, false);
            }
        });
    }

    private void handlePaymentDropped(JSONObject event, String eventId) {
        // User closed checkout — leave status as CREATED so they can retry.
        log.debug("Cashfree PAYMENT_USER_DROPPED webhook received, no action.");
    }

    private void handleRefund(JSONObject event, String eventId) {
        JSONObject data   = event.optJSONObject("data");
        if (data == null) return;
        JSONObject refund = data.optJSONObject("refund");
        if (refund == null) return;

        String cfPaymentId    = refund.optString("cf_payment_id", "");
        String refundStatus   = refund.optString("refund_status", "");

        if ("SUCCESS".equals(refundStatus)) {
            orderRepository.findByCfPaymentId(cfPaymentId).ifPresent(order -> {
                String prev = order.getStatus();
                order.setStatus("REFUNDED");
                order.setWebhookEventId(eventId);
                orderRepository.save(order);
                auditService.record(AuditAction.PAYMENT_REFUNDED, AuditModule.PAYMENT,
                        "CashfreeOrder", String.valueOf(order.getId()), prev, "REFUNDED");
                log.info("Webhook refund SUCCESS: order {} REFUNDED for cfPaymentId={}", order.getId(), cfPaymentId);
                if (unifiedOrders != null && order.getManaOrderId() != null) {
                    BigDecimal confirmed = refund.has("refund_amount") ? BigDecimal.valueOf(refund.optDouble("refund_amount")) : null;
                    unifiedOrders.completeGatewayRefund(
                            com.manacommunity.api.payments.model.PaymentGateway.CASHFREE, order.getManaOrderId(), confirmed);
                }
            });
        }
    }

    // ─── Refund ──────────────────────────────────────────────────────────────

    /** The society an order was paid in, or null when there is no such order. */
    @Transactional(readOnly = true)
    public Long societyOf(String manaOrderId) {
        return orderRepository.findByManaOrderId(manaOrderId)
                .map(order -> order.getCommunity().getId()).orElse(null);
    }

    /**
     * Initiates a refund for a PAID Cashfree order.
     *
     * <p>Calls {@code POST /orders/{id}/refunds} on the Cashfree API.
     * The final REFUNDED state is confirmed via the REFUND_STATUS_WEBHOOK;
     * this method transitions the local record to REFUND_PENDING.
     */
    @Transactional
    public CashfreeOrderResponse initiateRefund(String manaOrderId, BigDecimal refundAmount, String reason) {
        if (!gatewayRefundsEnabled) {
            throw new PaymentGatewayException("Refunds through the payment provider are not switched on yet.");
        }
        CashfreeOrder order = orderRepository.findByManaOrderId(manaOrderId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment order", "manaOrderId", manaOrderId));

        if (!"PAID".equals(order.getStatus())) {
            throw new PaymentGatewayException("Only PAID orders can be refunded. Current status: " + order.getStatus());
        }

        BigDecimal maxRefund = order.getAmount();
        if (refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            refundAmount = maxRefund;
        } else if (refundAmount.compareTo(maxRefund) > 0) {
            throw new PaymentGatewayException("Refund amount ₹" + refundAmount + " exceeds paid amount ₹" + maxRefund);
        }

        String cfRefundId = refundId(manaOrderId);

        Map<String, Object> body = new HashMap<>();
        body.put("refund_amount", refundAmount);
        body.put("refund_id", cfRefundId);
        if (reason != null && !reason.isBlank()) {
            body.put("refund_note", reason);
        }

        HttpHeaders headers = buildHeaders();
        headers.set("x-idempotency-key", UUID.nameUUIDFromBytes(cfRefundId.getBytes(StandardCharsets.UTF_8)).toString());

        try {
            try {
                restTemplate.exchange(
                        properties.getBaseUrl() + "/orders/" + manaOrderId + "/refunds",
                        HttpMethod.POST,
                        new HttpEntity<>(body, headers),
                        Map.class
                );
            } catch (HttpClientErrorException.Conflict | HttpClientErrorException.UnprocessableEntity e) {
                // An earlier try may have reached Cashfree without us recording it.
                requireSameRefund(manaOrderId, cfRefundId, refundAmount, e);
            }

            order.setStatus("REFUND_PENDING");
            orderRepository.save(order);
            auditService.record(AuditAction.PAYMENT_REFUND_INITIATED, AuditModule.PAYMENT,
                    "CashfreeOrder", String.valueOf(order.getId()));
            log.info("Refund initiated: manaOrderId={} cfRefundId={} amount=₹{}", manaOrderId, cfRefundId, refundAmount);

            return toResponse(order, false);

        } catch (RestClientException e) {
            log.error("Failed to initiate refund for order {}: {}", manaOrderId, e.getMessage(), e);
            throw new PaymentGatewayException("Refund request failed. Please try again or contact support.", e);
        }
    }

    /**
     * An order is refunded once, so its refund always has the same id: a retry after a lost reply cannot
     * pay twice. Cashfree allows at most 40 characters.
     */
    static String refundId(String manaOrderId) {
        String id = "REFUND-" + manaOrderId;
        return id.length() <= 40 ? id
                : "REFUND-" + UUID.nameUUIDFromBytes(manaOrderId.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
    }

    /** Returns when Cashfree already holds this refund for the same amount and has not turned it down. */
    private void requireSameRefund(String manaOrderId, String refundId, BigDecimal amount, RestClientException rejected) {
        Map<?, ?> existing;
        try {
            existing = restTemplate.exchange(
                    properties.getBaseUrl() + "/orders/" + manaOrderId + "/refunds/" + refundId,
                    HttpMethod.GET, new HttpEntity<>(buildHeaders()), Map.class).getBody();
        } catch (HttpClientErrorException.NotFound e) {
            throw rejected;
        }
        if (existing == null || existing.get("refund_amount") == null) throw rejected;
        String status = String.valueOf(existing.get("refund_status"));
        if ("CANCELLED".equals(status) || "REJECTED".equals(status)) {
            throw new PaymentGatewayException("Cashfree did not complete this refund (" + status + "). Please settle it in the Cashfree dashboard.");
        }
        BigDecimal sent = new BigDecimal(String.valueOf(existing.get("refund_amount")));
        if (sent.compareTo(amount) != 0) {
            throw new PaymentGatewayException("A refund of ₹" + sent + " was already sent for this order.");
        }
        log.info("Refund {} is already with Cashfree; recording it", refundId);
    }

    // ─── Business Workflow Dispatch ───────────────────────────────────────────

    /**
     * Routes a verified PAYMENT_SUCCESS to the relevant business module.
     * Currently handles SPORTS_REGISTRATION; extend with new cases as needed.
     */
    private void dispatchBusinessConfirmation(CashfreeOrder order) {
        if (order.getReferenceType() == null) return;
        switch (order.getReferenceType()) {
            case "SPORTS_REGISTRATION" -> confirmSportsRegistration(order);
            case "GROUP_BUY_ORDER" -> confirmGroupBuyOrder(order);
            case "MOBILITY_TRIP", "MOBILITY_CARPOOL" -> {
                if (mobilityPaymentCallbackService != null) {
                    mobilityPaymentCallbackService.confirmPayment(
                            order.getReferenceType(), order.getReferenceId(),
                            order.getManaOrderId(), order.getCfPaymentId(), "CASHFREE");
                }
            }
            case "MARKET_STALL_BOOKING" -> {
                if (order.getUser() != null) {
                    eventPublisher.publishEvent(new CashfreePaymentSucceededEvent(order.getReferenceType(), order.getReferenceId(), order.getUser().getId(), order.getAmount()));
                }
            }
            case "INTERIORS_MILESTONE" -> {
                if (interiorPaymentCallbackService != null) {
                    interiorPaymentCallbackService.confirmPayment(
                            order.getReferenceType(), order.getReferenceId(),
                            order.getManaOrderId(), order.getCfPaymentId(), "CASHFREE");
                }
            }
            default -> log.debug("No business confirmation handler for referenceType={}", order.getReferenceType());
        }
    }

    private void confirmSportsRegistration(CashfreeOrder order) {
        if (order.getUser() == null || order.getReferenceId() == null) {
            log.warn("Cannot confirm sports registration: missing user or referenceId on order {}", order.getManaOrderId());
            return;
        }
        Long eventId = order.getReferenceId();
        Long userId  = order.getUser().getId();

        regRepository.findFirstByEventIdAndUserIdAndStatus(
                eventId, userId, SportsEventRegistration.RegistrationStatus.PENDING)
            .ifPresentOrElse(reg -> {
                reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
                reg.setReviewedAt(LocalDateTime.now());
                regRepository.save(reg);
                log.info("Sports registration {} CONFIRMED after payment {}", reg.getId(), order.getManaOrderId());
            }, () -> log.warn("No PENDING sports registration found for eventId={} userId={} after payment {}",
                    eventId, userId, order.getManaOrderId()));
    }

    private void confirmGroupBuyOrder(CashfreeOrder order) {
        if (order.getReferenceId() == null) {
            log.warn("Cannot confirm group buy order: missing referenceId on order {}", order.getManaOrderId());
            return;
        }
        try {
            var confirmationService = groupBuyPaymentConfirmationService.getIfAvailable();
            if (confirmationService != null) {
                confirmationService.confirmPayment(
                        order.getReferenceId(),
                        order.getManaOrderId(),
                        order.getCfPaymentId(),
                        order.getPaymentMethod(),
                        order.getAmount()
                );
                log.info("Group buy payment confirmed for commerceOrderId={} via payment {}", order.getReferenceId(), order.getManaOrderId());
            } else {
                log.warn("GroupBuyPaymentConfirmationService not available to confirm group buy order {}", order.getManaOrderId());
            }
        } catch (Exception e) {
            log.error("Failed to confirm group buy order {}: {}", order.getManaOrderId(), e.getMessage(), e);
        }
    }

    // ─── Notification Dispatch ────────────────────────────────────────────────

    private void enqueueBusinessConfirmation(CashfreeOrder order) {
        if (order.getReferenceType() == null) return;
        if (sqsMessagePublisher != null && sqsProperties != null && paymentEventsSqsHandler != null) {
            var payload = new com.manacommunity.api.payments.sqs.PaymentEventsSqsHandler.CashfreeBusinessConfirmationPayload(
                    order.getManaOrderId(),
                    order.getCfPaymentId(),
                    order.getPaymentMethod(),
                    order.getAmount(),
                    order.getUser() != null ? order.getUser().getId() : null,
                    order.getReferenceType(),
                    order.getReferenceId()
            );
            sqsMessagePublisher.publishAfterCommit(
                    sqsProperties.getQueues().getPaymentEvents(),
                    "CASHFREE_BUSINESS_CONFIRMATION",
                    payload,
                    () -> dispatchBusinessConfirmation(order)
            );
        } else {
            dispatchBusinessConfirmation(order);
        }
    }

    private void enqueuePaymentNotification(CashfreeOrder order, boolean success) {
        if (order.getUser() == null) return;
        if (sqsMessagePublisher != null && sqsProperties != null && paymentEventsSqsHandler != null) {
            var payload = new com.manacommunity.api.payments.sqs.PaymentEventsSqsHandler.PaymentNotificationPayload(
                    order.getUser().getId(),
                    order.getManaOrderId(),
                    "CASHFREE",
                    order.getAmount(),
                    success,
                    order.getFailureReason()
            );
            sqsMessagePublisher.publishAfterCommit(
                    sqsProperties.getQueues().getPaymentEvents(),
                    "PAYMENT_NOTIFICATION",
                    payload,
                    () -> paymentEventsSqsHandler.deliverPaymentNotification(payload)
            );
        } else {
            dispatchPaymentNotification(order, success);
        }
    }

    private void dispatchPaymentNotification(CashfreeOrder order, boolean success) {
        if (order.getUser() == null) return;
        try {
            String title = success ? "Payment Successful" : "Payment Failed";
            String body  = success
                    ? String.format("Your payment of ₹%.2f was successful. Order ID: %s",
                          order.getAmount().doubleValue(), order.getManaOrderId())
                    : String.format("Your payment of ₹%.2f could not be completed. %s",
                          order.getAmount().doubleValue(),
                          order.getFailureReason() != null ? order.getFailureReason() : "Please try again.");

            notificationService.orchestrate(
                    UnifiedNotificationRequest.builder()
                            .recipientUserId(order.getUser().getId())
                            .category(NotificationCategory.FINANCIAL_BILLING)
                            .priority(NotificationPriority.HIGH)
                            .strategy(DeliveryStrategy.PREFERENCE_BASED)
                            .title(title)
                            .body(body)
                            .data(Map.of(
                                    "type",        "PAYMENT_" + (success ? "SUCCESS" : "FAILED"),
                                    "manaOrderId", order.getManaOrderId(),
                                    "amount",      order.getAmount().toPlainString()
                            ))
                            .build()
            );
        } catch (Exception e) {
            log.warn("Payment notification dispatch failed for order {}: {}", order.getManaOrderId(), e.getMessage());
        }
    }

    // ─── Queries ─────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<CashfreeOrderResponse> getMyOrders(Long userId, Long communityId, Pageable pageable) {
        return orderRepository.findByUserIdAndCommunityId(userId, communityId, pageable)
                .map(o -> toResponse(o, false));
    }

    @Transactional(readOnly = true)
    public Page<CashfreeOrderResponse> getCommunityOrders(Long communityId, Pageable pageable) {
        return orderRepository.findByCommunityId(communityId, pageable)
                .map(o -> toResponse(o, false));
    }

    @Transactional(readOnly = true)
    public CashfreeOrderResponse getById(Long id, Long communityId) {
        CashfreeOrder order = orderRepository.findById(id)
                .filter(o -> o.getCommunity().getId().equals(communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Payment order", id));
        return toResponse(order, false);
    }

    @Transactional(readOnly = true)
    public Page<CashfreeOrderResponse> getByReference(
            String referenceType, Long referenceId, Long communityId, Pageable pageable) {
        return orderRepository.findByReferenceTypeAndReferenceId(referenceType, referenceId, pageable)
                .map(o -> toResponse(o, false));
    }

    // ─── Admin Report ─────────────────────────────────────────────────────────

    /**
     * Paginated admin report with optional filters by status, referenceType, and date range.
     *
     * @param communityId target community
     * @param status      optional status filter (PAID, FAILED, etc.)
     * @param refType     optional referenceType filter (SPORTS_REGISTRATION, etc.)
     * @param from        optional window start (inclusive)
     * @param to          optional window end (inclusive)
     */
    @Transactional(readOnly = true)
    public Page<CashfreeOrderResponse> getAdminReport(
            Long communityId, String status, String refType,
            LocalDateTime from, LocalDateTime to, Pageable pageable) {
        return orderRepository.findForAdminReport(communityId, status, refType, from, to, pageable)
                .map(o -> toResponse(o, false));
    }

    /**
     * Aggregate payment statistics for the admin dashboard.
     */
    @Transactional(readOnly = true)
    public CashfreeAdminSummaryResponse getAdminSummary(
            Long communityId, LocalDateTime from, LocalDateTime to) {

        BigDecimal totalCollected = orderRepository.sumPaidAmount(communityId, from, to);
        BigDecimal totalRefunded  = orderRepository.sumRefundedAmount(communityId, from, to);

        Map<String, Long>       countByStatus  = new HashMap<>();
        Map<String, BigDecimal> amountByStatus = new HashMap<>();
        for (Object[] row : orderRepository.countAndSumByStatus(communityId, from, to)) {
            String status     = String.valueOf(row[0]);
            Long   count      = ((Number) row[1]).longValue();
            BigDecimal amount = (BigDecimal) row[2];
            countByStatus.put(status, count);
            amountByStatus.put(status, amount);
        }

        Map<String, Long>       countByRef   = new HashMap<>();
        Map<String, BigDecimal> revenueByRef = new HashMap<>();
        for (Object[] row : orderRepository.paidCountAndSumByReferenceType(communityId, from, to)) {
            String refType    = row[0] != null ? String.valueOf(row[0]) : "UNKNOWN";
            Long   count      = ((Number) row[1]).longValue();
            BigDecimal amount = (BigDecimal) row[2];
            countByRef.put(refType, count);
            revenueByRef.put(refType, amount);
        }

        return CashfreeAdminSummaryResponse.builder()
                .totalCollected(totalCollected)
                .totalRefunded(totalRefunded)
                .countByStatus(countByStatus)
                .amountByStatus(amountByStatus)
                .countByReferenceType(countByRef)
                .revenueByReferenceType(revenueByRef)
                .build();
    }

    // ─── Webhook Signature Verification ──────────────────────────────────────

    private static final long WEBHOOK_TOLERANCE_MS = 300_000L;

    /**
     * Cashfree webhook signature: HMAC-SHA256(timestamp + rawBody, secretKey),
     * then Base64-encoded, verified in constant time within a 5-minute replay window.
     */
    boolean verifyWebhookSignature(String payload, String signature, String timestamp) {
        if (payload == null || signature == null || signature.isBlank()
                || timestamp == null || timestamp.isBlank()) {
            return false;
        }
        String secret = properties != null ? properties.getWebhookSecret() : null;
        if (secret == null || !properties.hasWebhookSecret()) {
            log.warn("Cashfree webhook secret is not configured; rejecting webhook");
            return false;
        }
        if (!isWebhookTimestampFresh(timestamp.trim())) {
            log.warn("Cashfree webhook timestamp outside allowed {}ms replay window", WEBHOOK_TOLERANCE_MS);
            return false;
        }
        try {
            String signedPayload = timestamp + payload;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hmac     = mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8));
            String computed = Base64.getEncoder().encodeToString(hmac);
            return MessageDigest.isEqual(
                    computed.getBytes(StandardCharsets.UTF_8),
                    signature.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.debug("Webhook signature verification error: {}", e.getMessage());
            return false;
        }
    }

    private boolean isWebhookTimestampFresh(String timestamp) {
        try {
            long parsed = Long.parseLong(timestamp);
            // Cashfree emits epoch milliseconds (13 digits), though some callers pass epoch seconds (10 digits).
            long timestampMs = parsed < 1_000_000_000_000L ? parsed * 1000L : parsed;
            return Math.abs(System.currentTimeMillis() - timestampMs) <= WEBHOOK_TOLERANCE_MS;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    // ─── HTTP Helpers ─────────────────────────────────────────────────────────

    private HttpHeaders buildHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-api-version", properties.getApiVersion());
        headers.set("x-client-id", properties.getAppId());
        headers.set("x-client-secret", properties.getSecretKey());
        return headers;
    }

    // ─── Cashfree Response Parsing ────────────────────────────────────────────

    /**
     * Cashfree GET /orders/{id}/payments returns a list; find the latest SUCCESS or
     * the first entry's status.
     */
    private String extractPaymentStatus(Map<?, ?> body) {
        // The response may be a direct object (single payment) or a list.
        // Cashfree v3 wraps results in data array in some versions.
        try {
            if (body.containsKey("payment_status")) {
                return String.valueOf(body.get("payment_status"));
            }
            if (body.containsKey("data")) {
                Object data = body.get("data");
                if (data instanceof java.util.List<?> list && !list.isEmpty()) {
                    Map<?, ?> first = (Map<?, ?>) list.get(0);
                    Object val = first.get("payment_status");
                    return val != null ? String.valueOf(val) : "PENDING";
                }
            }
        } catch (Exception e) {
            log.debug("Could not parse payment_status from Cashfree response: {}", e.getMessage());
        }
        return "PENDING";
    }

    private String extractPaymentId(Map<?, ?> body) {
        try {
            if (body.containsKey("cf_payment_id")) {
                return String.valueOf(body.get("cf_payment_id"));
            }
            if (body.containsKey("data")) {
                Object data = body.get("data");
                if (data instanceof java.util.List<?> list && !list.isEmpty()) {
                    Map<?, ?> first = (Map<?, ?>) list.get(0);
                    Object val = first.get("cf_payment_id");
                    return val != null ? String.valueOf(val) : "";
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private String extractPaymentMethod(Map<?, ?> body) {
        try {
            if (body.containsKey("payment_group")) {
                return String.valueOf(body.get("payment_group"));
            }
            if (body.containsKey("data")) {
                Object data = body.get("data");
                if (data instanceof java.util.List<?> list && !list.isEmpty()) {
                    Map<?, ?> first = (Map<?, ?>) list.get(0);
                    Object val = first.get("payment_group");
                    return val != null ? String.valueOf(val) : "";
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private String extractEventDedupeKey(JSONObject event) {
        try {
            JSONObject data = event.optJSONObject("data");
            if (data != null) {
                JSONObject payment = data.optJSONObject("payment");
                if (payment != null) {
                    return payment.optString("cf_payment_id", event.optString("event_time", ""));
                }
                JSONObject order = data.optJSONObject("order");
                if (order != null) {
                    return order.optString("order_id", event.optString("event_time", ""));
                }
            }
        } catch (Exception ignored) {}
        return event.optString("event_time", "unknown");
    }

    // ─── Mapping ─────────────────────────────────────────────────────────────

    private CashfreeOrderResponse toResponse(CashfreeOrder order, boolean includeSessionId) {
        return CashfreeOrderResponse.builder()
                .id(order.getId())
                .manaOrderId(order.getManaOrderId())
                .cfOrderId(order.getCfOrderId())
                .amount(order.getAmount())
                .currency(order.getCurrency())
                .status(order.getStatus())
                .referenceType(order.getReferenceType())
                .referenceId(order.getReferenceId())
                .description(order.getDescription())
                .paymentMethod(order.getPaymentMethod())
                .failureReason(order.getFailureReason())
                .paidAt(order.getPaidAt())
                .createdAt(order.getCreatedAt())
                // Only expose session credentials on order creation.
                .paymentSessionId(includeSessionId ? order.getPaymentSessionId() : null)
                .appId(includeSessionId ? properties.getAppId() : null)
                .build();
    }
}
