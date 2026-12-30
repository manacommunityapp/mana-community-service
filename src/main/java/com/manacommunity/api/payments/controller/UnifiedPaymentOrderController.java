package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.config.dto.RecordManualPaymentRequest;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.dto.InitiateManaPayRequest;
import com.manacommunity.api.payments.dto.InitiateRefundRequest;
import com.manacommunity.api.payments.dto.UnifiedPaymentOrderResponse;
import com.manacommunity.api.payments.dto.VerifyPaymentRequest;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.user.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Unified REST controller for all payment order operations.
 *
 * <p>All feature modules (maintenance, events, sports, food, marketplace,
 * health, amenities, trips) must create a payment order here before
 * redirecting to any payment gateway.
 *
 * <p>Endpoint layout:
 * <ul>
 *   <li>{@code POST /api/payments/orders}                       — create order</li>
 *   <li>{@code GET  /api/payments/orders/{id}}                  — get order by id</li>
 *   <li>{@code POST /api/payments/orders/{id}/verify}           — server-side gateway verify</li>
 *   <li>{@code POST /api/payments/orders/{id}/refund}           — initiate refund</li>
 *   <li>{@code GET  /api/payments/orders?referenceType=&referenceId=} — by reference</li>
 * </ul>
 *
 * <p>Community isolation: all endpoints reject requests where the authenticated
 * principal's communityId does not match the payment order's communityId.
 */
@Slf4j
@Tag(name = "Payments", description = "Unified payment order lifecycle")
@RestController
@RequestMapping("/api/payments/orders")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class UnifiedPaymentOrderController {

    private final UnifiedPaymentOrderService orderService;
    private final PaymentOrderRepository     orderRepository;
    private final ObjectProvider<CashfreePaymentService> cashfreePaymentService;
    private final ObjectProvider<RazorpayPaymentService> razorpayPaymentService;
    private final com.manacommunity.api.payments.service.PayablePricing pricing;
    private final com.manacommunity.api.user.repository.AppUserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.InvoiceSettlementService invoiceSettlements;

    // ─── Create ──────────────────────────────────────────────────────────────────

    public ResponseEntity<UnifiedPaymentOrderResponse> createOrder(
            CreatePaymentOrderRequest request,
            UserPrincipal principal) {
        return createOrder(request, null, principal);
    }

    @Operation(summary = "Create a payment order before launching PG SDK")
    @PostMapping
    public ResponseEntity<UnifiedPaymentOrderResponse> createOrder(
            @Valid @RequestBody CreatePaymentOrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyHeader,
            @AuthenticationPrincipal UserPrincipal principal) {

        // Community isolation: reject cross-community order creation
        if (!principal.getCommunityId().equals(request.getCommunityId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "communityId in request does not match authenticated user's community");
        }

        // The amount comes from the record being paid for, never from the app.
        PaymentReferenceType type = request.getReferenceType();
        if (type == null || request.getReferenceId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "referenceType and referenceId are required");
        }
        if (type == PaymentReferenceType.MAINTENANCE_BILL) {
            // The caller's own invoice, and never more than is owed on it.
            request.setAmount(maintenancePrice(request.getReferenceId(), principal, request.getAmount()));
        } else if (pricing.supports(type)) {
            request.setAmount(pricing.priceForPayer(type, request.getReferenceId(),
                    principal.getCommunityId(), principal.getUserId()));
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Payments of type " + type + " cannot be raised here: no price is held for them");
        }

        // Prefer body idempotencyKey, then Idempotency-Key header.
        String suppliedKey = (request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank())
                ? request.getIdempotencyKey().trim()
                : (idempotencyHeader != null && !idempotencyHeader.isBlank() ? idempotencyHeader.trim() : null);

        // If the client omitted both keys on a single-payable entity, reuse any live in-progress order
        // so double-taps or network retries cannot spawn duplicate gateway orders.
        if (suppliedKey == null && type != PaymentReferenceType.MAINTENANCE_BILL && request.getGateway() != null) {
            var activeExisting = orderRepository
                    .findFirstByCommunityIdAndPayerUserIdAndReferenceTypeAndReferenceIdAndGatewayAndStatusInOrderByIdDesc(
                            principal.getCommunityId(),
                            principal.getUserId(),
                            type,
                            request.getReferenceId(),
                            request.getGateway(),
                            List.of(PaymentOrderStatus.INITIATED, PaymentOrderStatus.PENDING))
                    .orElse(null);
            if (activeExisting != null) {
                return ResponseEntity.status(HttpStatus.CREATED).body(resolveCheckoutResponse(activeExisting, principal));
            }
        }

        String key = suppliedKey != null ? suppliedKey : UUID.randomUUID().toString();
        key = "u" + principal.getUserId() + "-" + key;
        request.setIdempotencyKey(key.length() <= 128 ? key
                : "u" + principal.getUserId() + "-" + UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        // Stamp the payer from the authenticated principal — never trust frontend
        request.setPayerUserId(principal.getUserId());

        PaymentOrder order = orderService.createOrder(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(resolveCheckoutResponse(order, principal));
    }

    private UnifiedPaymentOrderResponse resolveCheckoutResponse(PaymentOrder order, UserPrincipal principal) {
        UnifiedPaymentOrderResponse response = UnifiedPaymentOrderResponse.from(order);
        if (order.getStatus() == PaymentOrderStatus.INITIATED && order.getGatewayOrderId() == null
                && (order.getGateway() == PaymentGateway.CASHFREE || order.getGateway() == PaymentGateway.RAZORPAY)) {
            response = openAtGateway(order, principal);
        } else if (order.getStatus() == PaymentOrderStatus.PENDING && order.getGatewayOrderId() != null) {
            response = reopenCheckout(order, principal);
        }
        return response;
    }

    /**
     * Raises the order at the payment gateway and records the gateway's order id, so the app
     * has something to open checkout with. If the primary gateway is down, the community's
     * fallback gateway is tried once.
     */
    private UnifiedPaymentOrderResponse openAtGateway(PaymentOrder order, UserPrincipal principal) {
        var payer = userRepository.findById(principal.getUserId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unknown user"));
        var community = payer.getCommunity();
        if (community == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your account is not linked to a community");
        }
        final UnifiedPaymentOrderResponse[] opened = new UnifiedPaymentOrderResponse[1];
        orderService.initiateWithFailover(order, current -> {
            if (current.getGateway() == PaymentGateway.CASHFREE) {
                CashfreePaymentService cashfree = cashfreePaymentService.getIfAvailable();
                if (cashfree == null) throw new IllegalStateException("Cashfree is not enabled");
                var created = cashfree.createForLedgerOrder(current, payer, community, null);
                PaymentOrder bound = orderService.bindGatewayOrder(current.getId(), PaymentGateway.CASHFREE, created.getManaOrderId());
                opened[0] = UnifiedPaymentOrderResponse.from(bound).withCashfree(created.getPaymentSessionId(), created.getAppId());
                return bound;
            }
            RazorpayPaymentService razorpay = razorpayPaymentService.getIfAvailable();
            if (razorpay == null) throw new IllegalStateException("Razorpay is not enabled");
            var created = razorpay.createForLedgerOrder(current, payer, community);
            PaymentOrder bound = orderService.bindGatewayOrder(current.getId(), PaymentGateway.RAZORPAY, created.getRazorpayOrderId());
            opened[0] = UnifiedPaymentOrderResponse.from(bound).withRazorpay(created.getKeyId());
            return bound;
        });
        return opened[0];
    }

    /** The same request sent again must reopen the existing gateway order, not raise a second one. */
    private UnifiedPaymentOrderResponse reopenCheckout(PaymentOrder order, UserPrincipal principal) {
        UnifiedPaymentOrderResponse response = UnifiedPaymentOrderResponse.from(order);
        try {
            if (order.getGateway() == PaymentGateway.CASHFREE) {
                var payer = userRepository.findById(principal.getUserId()).orElse(null);
                var cashfree = cashfreePaymentService.getIfAvailable();
                if (payer != null && cashfree != null) {
                    var existing = cashfree.getUserOrder(order.getGatewayOrderId(), payer);
                    return response.withCashfree(existing.getPaymentSessionId(), existing.getAppId());
                }
            } else if (order.getGateway() == PaymentGateway.RAZORPAY) {
                var razorpay = razorpayPaymentService.getIfAvailable();
                if (razorpay != null) {
                    return response.withRazorpay(razorpay.checkoutFor(order.getGatewayOrderId(), principal.getUserId()).getKeyId());
                }
            }
        } catch (RuntimeException e) {
            log.warn("[UnifiedPaymentOrderController] Could not reopen checkout for order {}: {}", order.getId(), e.getMessage());
        }
        return response;
    }

    // ─── Get ─────────────────────────────────────────────────────────────────────

    @Operation(summary = "Get a payment order by id")
    @GetMapping("/{id}")
    public ResponseEntity<UnifiedPaymentOrderResponse> getOrder(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {

        PaymentOrder order = loadAndAssertAccess(id, principal);
        return ResponseEntity.ok(UnifiedPaymentOrderResponse.from(order));
    }

    // ─── By reference ────────────────────────────────────────────────────────────

    @Operation(summary = "List payment orders for a business entity")
    @GetMapping
    public ResponseEntity<List<UnifiedPaymentOrderResponse>> getOrdersForReference(
            @RequestParam PaymentReferenceType referenceType,
            @RequestParam Long referenceId,
            @AuthenticationPrincipal UserPrincipal principal) {

        List<PaymentOrder> orders = orderRepository
            .findByReferenceTypeAndReferenceId(referenceType, referenceId);

        // Filter to this community only — community isolation
        List<UnifiedPaymentOrderResponse> result = orders.stream()
            .filter(o -> principal.getCommunityId().equals(o.getCommunityId()))
            .filter(o -> ownOrStaff(o, principal))
            .map(UnifiedPaymentOrderResponse::from)
            .toList();

        return ResponseEntity.ok(result);
    }

    // ─── Verify ──────────────────────────────────────────────────────────────────

    /**
     * Server-side gateway verification — MUST be called after the PG SDK callback.
     * Never accept the SDK result alone as payment confirmation.
     */
    @Operation(summary = "Verify payment status with the gateway (server-side)")
    @PostMapping("/{id}/verify")
    public ResponseEntity<UnifiedPaymentOrderResponse> verifyPayment(
            @PathVariable Long id,
            @RequestBody(required = false) VerifyPaymentRequest checkoutResult,
            @AuthenticationPrincipal UserPrincipal principal) {

        PaymentOrder order = loadAndAssertAccess(id, principal);

        // Terminal states don't need re-verification
        if (order.getStatus().isTerminal()) {
            return ResponseEntity.ok(UnifiedPaymentOrderResponse.from(order));
        }

        try {
            if (order.getGateway() == PaymentGateway.CASHFREE) {
                verifyCashfree(order);
            } else if (order.getGateway() == PaymentGateway.RAZORPAY) {
                verifyRazorpay(order, checkoutResult);
            }
        } catch (Exception e) {
            log.warn("[UnifiedPaymentOrderController] Verification failed for order id={}: {}",
                id, e.getMessage());
            // Don't surface gateway errors to the frontend — return current stored status
        }

        // Reload after potential status update
        return ResponseEntity.ok(UnifiedPaymentOrderResponse.from(
            orderRepository.findById(id).orElse(order)));
    }

    // ─── ManaPay (wallet) ────────────────────────────────────────────────────────

    /**
     * Initiates a ManaPay wallet payment for an order previously created with
     * gateway=MANA_PAY.  Wallet debit is synchronous — the response will be
     * SUCCESS or FAILED immediately (no PG redirect).
     *
     * <p>Financial rule: amount comes from the stored order — never from this request.
     */
    @Operation(summary = "Pay via ManaPay wallet (synchronous internal debit)")
    @PostMapping("/mana-pay/initiate")
    public ResponseEntity<UnifiedPaymentOrderResponse> initiateManaPayPayment(
            @Valid @RequestBody InitiateManaPayRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {

        PaymentOrder order = loadAndAssertAccess(body.getOrderId(), principal);

        // The wallet debited is the payer's, so only the payer may start it, and only while it is still due.
        if (!principal.getUserId().equals(order.getPayerUserId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the payer can pay this order");
        }
        assertStillDue(order, principal);
        PaymentOrder updated = orderService.initiateManaPayOrder(order.getId());
        return ResponseEntity.ok(UnifiedPaymentOrderResponse.from(updated));
    }

    // ─── Refund ──────────────────────────────────────────────────────────────────

    @Operation(summary = "Initiate a refund for a successful payment")
    @PostMapping("/{id}/refund")
    public ResponseEntity<UnifiedPaymentOrderResponse> initiateRefund(
            @PathVariable Long id,
            @Valid @RequestBody InitiateRefundRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {

        PaymentOrder order = loadAndAssertAccess(id, principal);

        PaymentControllerAuth.requireFinanceStaff(principal);
        PaymentOrder updated = orderService.initiateRefund(order.getId(), body.getAmount());
        return ResponseEntity.ok(UnifiedPaymentOrderResponse.from(updated));
    }

    // ─── Internal helpers ────────────────────────────────────────────────────────

    private PaymentOrder loadAndAssertAccess(Long id, UserPrincipal principal) {
        PaymentOrder order = orderRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Payment order not found: " + id));
        if (!principal.getCommunityId().equals(order.getCommunityId()) || !ownOrStaff(order, principal)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Access denied to payment order " + id);
        }
        return order;
    }

    private static boolean ownOrStaff(PaymentOrder order, UserPrincipal principal) {
        return principal.getUserId().equals(order.getPayerUserId())
                || com.manacommunity.api.rbac.service.ErpTenantGuard.isCommunityStaff(principal);
    }

    private java.math.BigDecimal maintenancePrice(Long invoiceId, UserPrincipal principal, java.math.BigDecimal requested) {
        if (invoiceSettlements == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Maintenance payments are unavailable");
        }
        return invoiceSettlements.priceOrder(invoiceId, principal.getCommunityId(), principal.getUserId(),
                com.manacommunity.api.rbac.service.ErpTenantGuard.isCommunityStaff(principal), requested);
    }

    private void assertStillDue(PaymentOrder order, UserPrincipal principal) {
        if (order.getReferenceType() == PaymentReferenceType.MAINTENANCE_BILL) {
            maintenancePrice(order.getReferenceId(), principal, order.getAmount());
            return;
        }
        if (!pricing.supports(order.getReferenceType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This payment type cannot be paid here");
        }
        java.math.BigDecimal price = pricing.priceForPayer(order.getReferenceType(), order.getReferenceId(),
                order.getCommunityId(), order.getPayerUserId());
        if (order.getAmount().compareTo(price) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The price has changed. Start the payment again.");
        }
    }

    private void verifyCashfree(PaymentOrder order) {
        if (order.getGatewayOrderId() == null) return;
        // CashfreePaymentService.verifyPayment() fetches live status from Cashfree, updates
        // the CashfreeOrder record, and calls dispatchBusinessConfirmation() which fires
        // GatewayPaymentCapturedEvent / markSuccess() internally.  The controller must NOT
        // call markSuccess() a second time — just trigger the service and let the state
        // machine transitions happen through the canonical path.
        cashfreePaymentService.ifAvailable(service -> service.verifyPayment(order.getGatewayOrderId()));
    }

    /**
     * Razorpay confirms through a signature the checkout hands back: the payment id and signature
     * are checked against the order id held here, so they cannot be made up by the app.
     */
    private void verifyRazorpay(PaymentOrder order, VerifyPaymentRequest checkoutResult) {
        if (order.getGatewayOrderId() == null || checkoutResult == null
                || checkoutResult.getRazorpayPaymentId() == null || checkoutResult.getRazorpaySignature() == null) return;
        razorpayPaymentService.ifAvailable(service -> {
            VerifyPaymentRequest req = new VerifyPaymentRequest();
            req.setRazorpayOrderId(order.getGatewayOrderId());
            req.setRazorpayPaymentId(checkoutResult.getRazorpayPaymentId());
            req.setRazorpaySignature(checkoutResult.getRazorpaySignature());
            // A valid signature marks the Razorpay record paid and the ledger order with it.
            service.verifyPayment(req, order.getCommunityId());
        });
    }

    // ─── Manual payment ──────────────────────────────────────────────────────────

    /**
     * Records an offline payment (cash/cheque/UPI) made directly to the community.
     * Only community admins, finance admins, and cashiers may call this.
     */
    @Operation(summary = "Record a manual (offline) payment for a community order")
    @PostMapping("/manual")
    @PreAuthorize("hasAnyRole('COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','CASHIER','ADMIN','SUPER_ADMIN')")
    public ResponseEntity<UnifiedPaymentOrderResponse> recordManualPayment(
            @RequestBody RecordManualPaymentRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {

        // Community isolation
        Long principalCommunityId = principal.getCommunityId();
        if (principalCommunityId == null || !principalCommunityId.equals(req.getCommunityId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "communityId in request does not match authenticated user's community");
        }

        if (req.getAmount() == null || req.getAmount().signum() <= 0 || req.getReferenceType() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A payment type and a positive amount are required");
        }
        if (req.getReferenceType() == PaymentReferenceType.MAINTENANCE_BILL) {
            maintenancePrice(req.getReferenceId(), principal, req.getAmount());
        } else if (pricing.supports(req.getReferenceType())) {
            var payable = pricing.find(req.getReferenceType(), req.getReferenceId(), principalCommunityId, req.getPayerUserId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "No such record in your community"));
            if (req.getPayerUserId() == null) {
                req.setPayerUserId(payable.ownerId());
            }
        }

        PaymentOrder recorded = orderService.recordManualPayment(req, principal.getId());
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(UnifiedPaymentOrderResponse.from(recorded));
    }
}
