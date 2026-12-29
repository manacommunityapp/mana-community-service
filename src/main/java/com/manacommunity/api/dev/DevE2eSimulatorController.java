package com.manacommunity.api.dev;

import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWalletTransaction;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.model.BillingRun;
import com.manacommunity.api.model.BillingRunLineItem;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.BillingRunRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Non-production end-to-end QA harness enabling wallet top-ups, simulated gateway captures,
 * and itemized sample maintenance invoices when live Razorpay/Cashfree/bank credentials
 * are not yet provisioned. Never loaded in the {@code prod} Spring profile.
 */
@Slf4j
@Profile({"dev", "local"})
@RestController
@RequestMapping("/api/dev/simulator")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class DevE2eSimulatorController {

    private static final BigDecimal MAX_DEV_TOPUP = new BigDecimal("100000.00");

    private final WalletEngine walletEngine;
    private final UnifiedPaymentOrderService paymentOrderService;
    private final PaymentOrderRepository paymentOrderRepository;
    private final AppUserRepository userRepository;
    private final BillingRunRepository billingRunRepository;
    private final InvoiceRepository invoiceRepository;
    private final BillingRunLineItemRepository lineItemRepository;

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(Map.of(
                "active", true,
                "mode", "DEV_SIMULATOR",
                "capabilities", List.of("wallet_topup", "order_settle", "sample_invoice")
        ));
    }

    @PostMapping("/wallet/topup")
    @Transactional
    public ResponseEntity<Map<String, Object>> topUpWallet(
            @RequestBody(required = false) WalletTopupRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        BigDecimal amount = (req != null && req.amount() != null)
                ? req.amount() : new BigDecimal("5000.00");
        if (amount.compareTo(BigDecimal.ZERO) <= 0 || amount.compareTo(MAX_DEV_TOPUP) > 0) {
            throw new IllegalArgumentException("Simulated top-up must be between 0.01 and " + MAX_DEV_TOPUP);
        }

        Long targetUserId = (req != null && req.residentUserId() != null)
                ? req.residentUserId() : principal.getId();
        if (!targetUserId.equals(principal.getId())) {
            if (!isSocietyOrPlatformAdmin(principal)) {
                throw new AccessDeniedException("Only admins can credit another user's dev wallet.");
            }
            AppUser target = userRepository.findById(targetUserId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Target user not found"));
            requireSameCommunityUnlessSuperAdmin(principal, target.getCommunity());
        }

        String narration = (req != null && req.note() != null && !req.note().isBlank())
                ? req.note().trim() : "Dev E2E simulator wallet credit";
        CfbosWalletTransaction txn = walletEngine.creditWallet(
                targetUserId, amount, WalletTransactionType.TOPUP, "DEV_SIMULATOR", 0L, narration);

        log.info("[DEV-SIM] Credited wallet userId={} amount={} balanceAfter={} byUser={}",
                targetUserId, amount, txn.getBalanceAfter(), principal.getId());

        return ResponseEntity.ok(Map.of(
                "userId", targetUserId,
                "amount", amount,
                "balanceAfter", txn.getBalanceAfter(),
                "transactionId", txn.getId()
        ));
    }

    @PostMapping("/orders/{orderId}/settle")
    @Transactional
    public ResponseEntity<Map<String, Object>> settleOrder(
            @PathVariable Long orderId,
            @RequestBody(required = false) SettleOrderRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        PaymentOrder order = paymentOrderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "PaymentOrder not found"));

        boolean isOwner = order.getPayerUserId() != null && order.getPayerUserId().equals(principal.getId());
        boolean isAdmin = isSocietyOrPlatformAdmin(principal)
                && (hasSuperAdminRole(principal)
                || (principal.getCommunityId() != null && principal.getCommunityId().equals(order.getCommunityId())));
        if (!isOwner && !isAdmin) {
            throw new AccessDeniedException("You cannot settle another user's payment order.");
        }

        if (order.getStatus() != PaymentOrderStatus.INITIATED
                && order.getStatus() != PaymentOrderStatus.PENDING
                && order.getStatus() != PaymentOrderStatus.EXPIRED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Order #" + orderId + " is already in terminal/post-capture state: " + order.getStatus());
        }

        String outcome = (req != null && req.outcome() != null) ? req.outcome().trim().toUpperCase() : "SUCCESS";
        if (order.getStatus() == PaymentOrderStatus.INITIATED) {
            String gwOrderId = order.getGatewayOrderId() != null ? order.getGatewayOrderId() : "DEV-GW-" + order.getId();
            order = paymentOrderService.bindGatewayOrder(order.getId(), order.getGateway(), gwOrderId);
        }

        PaymentOrder settled;
        if ("FAILED".equals(outcome)) {
            String reason = (req != null && req.failureReason() != null && !req.failureReason().isBlank())
                    ? req.failureReason().trim() : "Simulated failure via dev harness";
            settled = paymentOrderService.markFailed(order.getIdempotencyKey(), reason);
        } else if ("SUCCESS".equals(outcome)) {
            String gwPayId = "DEV-PAY-" + order.getId() + "-" + UUID.randomUUID().toString().substring(0, 6);
            String gwOrderId = order.getGatewayOrderId() != null ? order.getGatewayOrderId() : "DEV-GW-" + order.getId();
            settled = paymentOrderService.markSuccess(order.getIdempotencyKey(), gwPayId, gwOrderId);
        } else {
            throw new IllegalArgumentException("Unsupported outcome: " + outcome + " (expected SUCCESS or FAILED)");
        }

        log.info("[DEV-SIM] Settled orderId={} outcome={} status={} byUser={}",
                orderId, outcome, settled.getStatus(), principal.getId());

        return ResponseEntity.ok(Map.of(
                "orderId", settled.getId(),
                "status", settled.getStatus().name(),
                "referenceType", settled.getReferenceType() != null ? settled.getReferenceType().name() : "",
                "referenceId", settled.getReferenceId() != null ? settled.getReferenceId() : 0L,
                "amount", settled.getAmount()
        ));
    }

    @PostMapping("/invoices/sample")
    @Transactional
    public ResponseEntity<Map<String, Object>> createSampleMaintenanceInvoice(
            @RequestBody(required = false) SampleInvoiceRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        Long targetUserId = (req != null && req.residentUserId() != null)
                ? req.residentUserId() : principal.getId();
        if (!targetUserId.equals(principal.getId()) && !isSocietyOrPlatformAdmin(principal)) {
            throw new AccessDeniedException("Only admins can generate invoices for another user.");
        }

        AppUser resident = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        Community community = resident.getCommunity();
        if (community == null) {
            throw new IllegalStateException("Resident must belong to a community to receive a sample invoice.");
        }
        if (!targetUserId.equals(principal.getId())) {
            requireSameCommunityUnlessSuperAdmin(principal, community);
        }

        InvoiceBundle bundle = buildAndSaveSampleInvoice(
                resident, community, req,
                billingRunRepository, invoiceRepository, lineItemRepository);

        return ResponseEntity.ok(Map.of(
                "invoiceId", bundle.invoice().getId(),
                "invoiceNumber", bundle.invoice().getInvoiceNumber(),
                "totalAmount", bundle.invoice().getTotalAmount(),
                "status", bundle.invoice().getStatus(),
                "lineItemId", bundle.lineItem().getId()
        ));
    }

    static InvoiceBundle buildAndSaveSampleInvoice(
            AppUser resident,
            Community community,
            SampleInvoiceRequest req,
            BillingRunRepository billingRunRepository,
            InvoiceRepository invoiceRepository,
            BillingRunLineItemRepository lineItemRepository) {
        BigDecimal maint = positiveOrDefault(req != null ? req.maintenanceAmount() : null, new BigDecimal("2500.00"));
        BigDecimal sinking = positiveOrDefault(req != null ? req.sinkingFund() : null, new BigDecimal("500.00"));
        BigDecimal water = positiveOrDefault(req != null ? req.waterCharges() : null, new BigDecimal("400.00"));
        BigDecimal parking = positiveOrDefault(req != null ? req.parkingCharges() : null, new BigDecimal("300.00"));
        BigDecimal total = maint.add(sinking).add(water).add(parking);

        LocalDate today = LocalDate.now();
        BillingRun run = billingRunRepository
                .findByCommunityIdAndBillingMonthAndBillingYearAndRunType(
                        community.getId(), today.getMonthValue(), today.getYear(), "MAINTENANCE")
                .orElseGet(() -> billingRunRepository.save(BillingRun.builder()
                        .idempotencyKey("DEV-RUN-" + community.getId() + "-" + today.getYear() + "-" + today.getMonthValue())
                        .community(community)
                        .billingMonth(today.getMonthValue())
                        .billingYear(today.getYear())
                        .runType("MAINTENANCE")
                        .status("COMPLETED")
                        .totalFlats(1)
                        .processedFlats(1)
                        .totalAmount(total)
                        .gstAmount(BigDecimal.ZERO)
                        .startedAt(LocalDateTime.now())
                        .completedAt(LocalDateTime.now())
                        .build()));

        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Invoice invoice = invoiceRepository.save(Invoice.builder()
                .invoiceNumber("INV-DEV-" + today.getYear() + "-" + suffix)
                .resident(resident)
                .community(community)
                .taxableAmount(total)
                .cgst(BigDecimal.ZERO)
                .sgst(BigDecimal.ZERO)
                .totalAmount(total)
                .dueDate(today.plusDays(15))
                .status("UNPAID")
                .build());

        String flatLabel = (resident.getFlatNo() != null && !resident.getFlatNo().isBlank())
                ? resident.getFlatNo() : ("DEV-" + resident.getId());
        BillingRunLineItem item = lineItemRepository.save(BillingRunLineItem.builder()
                .billingRun(run)
                .resident(resident)
                .flatNo(flatLabel)
                .maintenanceAmount(maint)
                .sinkingFund(sinking)
                .waterCharges(water)
                .parkingCharges(parking)
                .discountAmount(BigDecimal.ZERO)
                .penaltyAmount(BigDecimal.ZERO)
                .cgst(BigDecimal.ZERO)
                .sgst(BigDecimal.ZERO)
                .totalAmount(total)
                .dueDate(invoice.getDueDate())
                .status("GENERATED")
                .invoice(invoice)
                .processedAt(LocalDateTime.now())
                .build());

        return new InvoiceBundle(invoice, item);
    }

    private static BigDecimal positiveOrDefault(BigDecimal v, BigDecimal fallback) {
        return (v != null && v.compareTo(BigDecimal.ZERO) >= 0) ? v : fallback;
    }

    private static boolean hasSuperAdminRole(UserPrincipal principal) {
        return principal != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    private static boolean isSocietyOrPlatformAdmin(UserPrincipal principal) {
        if (hasSuperAdminRole(principal)) return true;
        return principal.getAuthorities().stream().anyMatch(a -> {
            String auth = a.getAuthority();
            return "ROLE_ADMIN".equals(auth)
                    || "ROLE_COMMUNITY_ADMIN".equals(auth)
                    || "ROLE_SOCIETY_ADMIN".equals(auth);
        });
    }

    private static void requireSameCommunityUnlessSuperAdmin(UserPrincipal principal, Community targetCommunity) {
        if (hasSuperAdminRole(principal)) return;
        Long targetCommId = targetCommunity != null ? targetCommunity.getId() : null;
        if (principal.getCommunityId() == null || !principal.getCommunityId().equals(targetCommId)) {
            throw new AccessDeniedException("Cross-community simulator access denied.");
        }
    }

    public record WalletTopupRequest(BigDecimal amount, Long residentUserId, String note) {}
    public record SettleOrderRequest(String outcome, String failureReason) {}
    public record SampleInvoiceRequest(
            Long residentUserId,
            BigDecimal maintenanceAmount,
            BigDecimal sinkingFund,
            BigDecimal waterCharges,
            BigDecimal parkingCharges) {}
    record InvoiceBundle(Invoice invoice, BillingRunLineItem lineItem) {}
}
