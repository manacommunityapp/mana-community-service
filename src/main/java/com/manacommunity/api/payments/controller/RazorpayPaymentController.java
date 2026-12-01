package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.dto.CreateOrderRequest;
import com.manacommunity.api.payments.dto.PaymentOrderResponse;
import com.manacommunity.api.payments.dto.VerifyPaymentRequest;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST controller for all Razorpay payment operations.
 *
 * <p>Disabled entirely when {@code app.razorpay.enabled=false} (returns 404).
 * Endpoint layout:
 * <ul>
 *   <li>{@code POST /api/payments/razorpay/orders}   — create a Razorpay order</li>
 *   <li>{@code POST /api/payments/razorpay/verify}   — verify payment after checkout</li>
 *   <li>{@code POST /api/payments/razorpay/webhook}  — Razorpay server-to-server webhook</li>
 *   <li>{@code GET  /api/payments/razorpay/orders}   — member's payment history</li>
 *   <li>{@code GET  /api/payments/razorpay/orders/community} — all community orders (admin)</li>
 *   <li>{@code GET  /api/payments/razorpay/orders/{id}}      — single order by DB id</li>
 * </ul>
 */
@Slf4j
@Tag(name = "Payments", description = "Razorpay payment operations")
@RestController
@RequestMapping("/api/payments/razorpay")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.razorpay.enabled", havingValue = "true")
public class RazorpayPaymentController {

    private final RazorpayPaymentService paymentService;
    private final LoggedInUserService    loggedInUserService;

    /**
     * Step 1: Create a Razorpay order.
     *
     * <p>Returns the order data — including the publishable {@code keyId} — that
     * the frontend uses to open the Razorpay checkout modal. Any authenticated
     * user may call this.
     */
    @Operation(summary = "Create Razorpay payment order")
    @PostMapping("/orders")
    public ResponseEntity<PaymentOrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        PaymentOrderResponse response = paymentService.createOrder(req, user, user.getCommunity());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Step 2: Verify payment after the Razorpay checkout modal succeeds.
     *
     * <p>The frontend sends the three IDs returned by Razorpay's success handler.
     * The backend verifies the HMAC-SHA256 signature before marking the order PAID.
     * Never trust the frontend callback result alone — always verify server-side.
     */
    @Operation(summary = "Verify Razorpay payment signature")
    @PostMapping("/verify")
    public ResponseEntity<PaymentOrderResponse> verifyPayment(
            @Valid @RequestBody VerifyPaymentRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(paymentService.verifyPayment(req, communityId));
    }

    /**
     * @deprecated Duplicate Razorpay webhook endpoint. Update the Razorpay dashboard
     * to use the canonical handler at POST /api/payments/webhooks/razorpay
     * (PaymentWebhookReconciliationController) which performs inline HMAC-SHA256 validation.
     */
    @Deprecated
    @Operation(summary = "Razorpay webhook — DEPRECATED, use /api/payments/webhooks/razorpay")
    @PostMapping("/webhook")
    public ResponseEntity<Map<String, String>> webhook(
            @RequestBody String payload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        log.warn("[WEBHOOK][RAZORPAY] Request to deprecated /api/payments/razorpay/webhook — " +
                "update Razorpay dashboard to /api/payments/webhooks/razorpay");
        return ResponseEntity.status(HttpStatus.GONE)
                .body(Map.of("error", "This webhook URL is deprecated.",
                             "canonical", "/api/payments/webhooks/razorpay"));
    }

    /**
     * Current user's payment history within their community (paginated, newest first).
     */
    @Operation(summary = "Get my payment orders")
    @GetMapping("/orders")
    public ResponseEntity<Page<PaymentOrderResponse>> getMyOrders(
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(
                paymentService.getMyOrders(user.getId(), user.getCommunity().getId(), pageable));
    }

    /**
     * All community payment orders — intended for admin reporting (paginated).
     */
    @Operation(summary = "Get all community payment orders (admin)")
    @GetMapping("/orders/community")
    public ResponseEntity<Page<PaymentOrderResponse>> getCommunityOrders(
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(
                paymentService.getCommunityOrders(user.getCommunity().getId(), pageable));
    }

    /**
     * Look up a single order by its local DB ID.
     */
    @Operation(summary = "Get payment order by ID")
    @GetMapping("/orders/{id}")
    public ResponseEntity<PaymentOrderResponse> getById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(paymentService.getById(id, user.getCommunity().getId()));
    }

    /**
     * All orders for a specific business entity (e.g. all payments for event #42).
     */
    @Operation(summary = "Get payment orders for a specific business entity")
    @GetMapping("/orders/by-reference")
    public ResponseEntity<Page<PaymentOrderResponse>> getByReference(
            @RequestParam String referenceType,
            @RequestParam Long   referenceId,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(
                paymentService.getByReference(
                        referenceType, referenceId, user.getCommunity().getId(), pageable));
    }
}
