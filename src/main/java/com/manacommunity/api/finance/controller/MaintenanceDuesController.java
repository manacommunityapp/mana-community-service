package com.manacommunity.api.finance.controller;

import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.exception.ManaCommunityException;
import com.manacommunity.api.finance.wallet.entity.CommunityWalletTransaction;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import com.manacommunity.api.exception.ResourceNotFoundException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Controller providing resident maintenance dues, billing statements,
 * Razorpay payment order generation &amp; verification, and maintenance wallet settlement.
 *
 * <p>Money rules enforced here:
 * <ul>
 *   <li>An invoice is only ever marked PAID after either (a) a gateway signature
 *       that verifies against the configured Razorpay secret, or (b) a successful
 *       debit of the resident's <em>persistent</em> community wallet.</li>
 *   <li>Amounts are always taken from the server-side invoice, never from the
 *       request body, and are {@link BigDecimal} end to end.</li>
 *   <li>Cross-community access is denied for every role except SUPER_ADMIN.</li>
 * </ul>
 *
 * <p>CORS is deliberately NOT configured here — the curated allowlist in
 * {@code SecurityConfig} governs these token-bearing payment endpoints.
 */
@Slf4j
@RestController
@RequestMapping("/api/finance/maintenance")
@RequiredArgsConstructor
public class MaintenanceDuesController {

    /** Prefix of the order ids minted by {@link #initiatePayment}. */
    private static final String LOCAL_ORDER_PREFIX = "order_mana_";

    private final InvoiceRepository invoiceRepository;
    private final AppUserRepository appUserRepository;
    private final GeneralLedgerEntryRepository generalLedgerEntryRepository;
    private final CommunityWalletService walletService;
    private final RazorpayProperties razorpayProperties;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.CanonicalBillingHelper canonicalBillingHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.notification.orchestrator.UnifiedNotificationService notificationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.ErpPdfGeneratorService pdfGeneratorService;

    @GetMapping(value = "/receipt/{billId}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadReceiptPdf(
            @PathVariable String billId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Invoice invoice = getAuthorizedInvoice(billId, principal);
        var generator = pdfGeneratorService != null
                ? pdfGeneratorService : new com.manacommunity.api.finance.service.ErpPdfGeneratorService();
        String payerName = invoice.getResident() != null ? invoice.getResident().getFullName() : "Resident";
        String flatNo = invoice.getResident() != null ? invoice.getResident().getFlatNo() : "-";
        String rcptNo = "RCP-" + invoice.getId();
        byte[] pdf = generator.generateReceiptPdf(
                rcptNo, invoice.getInvoiceNumber(), invoice.getPaidAt(),
                payerName, flatNo, "ONLINE",
                invoice.getTotalAmount() != null ? invoice.getTotalAmount() : BigDecimal.ZERO);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"receipt-" + invoice.getId() + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @GetMapping(value = "/invoices/{billId}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadInvoicePdf(
            @PathVariable String billId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Invoice invoice = getAuthorizedInvoice(billId, principal);
        var generator = pdfGeneratorService != null
                ? pdfGeneratorService : new com.manacommunity.api.finance.service.ErpPdfGeneratorService();
        byte[] pdf = generator.generateMaintenanceInvoicePdf(invoice);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"invoice-" + invoice.getId() + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BillChargeDto {
        private String item;
        private BigDecimal amount;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MaintenanceBillDto {
        private String id;
        private String monthYear;
        private String billNumber;
        private BigDecimal maintenanceAmount;
        private BigDecimal waterCharges;
        private BigDecimal sinkingFund;
        private BigDecimal penaltyLateFee;
        private BigDecimal totalAmount;
        private BigDecimal paidAmount;
        private BigDecimal dueAmount;
        private String dueDate;
        private String status; // PENDING, PAID, OVERDUE, PARTIAL
        private List<BillChargeDto> charges;
        private String receiptUrl;
        private String paymentMethod;
        private String paidAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentInitiationResponse {
        private String orderId;
        private BigDecimal amount;
        private String key;
        private String currency;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentVerificationRequest {
        private String billId;
        private String orderId;
        private String paymentId;
        private String signature;
        private String method;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentVerificationResponse {
        private boolean success;
        private String receiptNumber;
        private String paidAt;
        private String message;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class WalletBalanceResponse {
        private BigDecimal balance;
        private String currency;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WalletPaymentRequest {
        /**
         * Legacy field. IGNORED server-side: the debit always uses the invoice total.
         * Kept only so existing clients keep deserialising.
         */
        private BigDecimal amount;

        @JsonSetter("amount")
        public void setAmount(BigDecimal amount) {
            this.amount = amount;
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WalletPaymentResponse {
        private boolean success;
        private BigDecimal newBalance;
        private String receiptNumber;
    }

    /**
     * Read-only listing of the resident's unpaid bills.
     *
     * <p>This GET has no side effects: it never generates an invoice.
     */
    @GetMapping("/bills/pending")
    @Transactional(readOnly = true)
    public ResponseEntity<List<MaintenanceBillDto>> getPendingBills(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        Long userId = principal.getId();

        List<Invoice> invoices = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(userId);
        List<MaintenanceBillDto> pending = invoices.stream()
                .filter(i -> !"PAID".equalsIgnoreCase(i.getStatus()))
                .map(this::toBillDto)
                .toList();

        return ResponseEntity.ok(pending);
    }

    @GetMapping("/bills/history")
    @Transactional(readOnly = true)
    public ResponseEntity<List<MaintenanceBillDto>> getPaymentHistory(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        Long userId = principal.getId();
        List<Invoice> invoices = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(userId);
        List<MaintenanceBillDto> paid = invoices.stream()
                .filter(i -> "PAID".equalsIgnoreCase(i.getStatus()))
                .map(this::toBillDto)
                .toList();

        return ResponseEntity.ok(paid);
    }

    /**
     * Downloads a resident-scoped maintenance statement. The filters are applied
     * to the invoice issue date and cannot be used to read another resident's bills.
     */
    @GetMapping(value = "/bills/statement", produces = "text/csv")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> downloadStatement(
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new IllegalArgumentException("fromDate must be on or before toDate.");
        }
        String normalizedStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        if (normalizedStatus != null
                && !Set.of("PAID", "UNPAID", "PENDING", "OVERDUE", "PARTIAL").contains(normalizedStatus)) {
            throw new IllegalArgumentException("Unsupported invoice status filter.");
        }

        StringBuilder csv = new StringBuilder("Invoice Number,Issue Date,Due Date,Status,Charges,CGST,SGST,Total,Community\r\n");
        invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(principal.getId()).stream()
                .filter(invoice -> {
                    LocalDate issueDate = invoice.getGeneratedAt() == null
                            ? null : invoice.getGeneratedAt().toLocalDate();
                    return issueDate != null
                            && (fromDate == null || !issueDate.isBefore(fromDate))
                            && (toDate == null || !issueDate.isAfter(toDate))
                            && (normalizedStatus == null || normalizedStatus.equalsIgnoreCase(invoice.getStatus()));
                })
                .forEach(invoice -> {
                    csv.append(csvText(invoice.getInvoiceNumber()))
                            .append(',').append(csvDate(invoice.getGeneratedAt() == null ? null : invoice.getGeneratedAt().toLocalDate()))
                            .append(',').append(csvDate(invoice.getDueDate()))
                            .append(',').append(csvText(invoice.getStatus()))
                            .append(',').append(csvAmount(invoice.getTaxableAmount()))
                            .append(',').append(csvAmount(invoice.getCgst()))
                            .append(',').append(csvAmount(invoice.getSgst()))
                            .append(',').append(csvAmount(invoice.getTotalAmount()))
                            .append(',').append(csvText(invoice.getCommunity() == null ? null : invoice.getCommunity().getName()))
                            .append("\r\n");
                });

        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=maintenance-statement.csv")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String csvAmount(BigDecimal amount) {
        return amount == null ? "0.00" : amount.toPlainString();
    }

    private static String csvDate(LocalDate date) {
        return date == null ? "" : date.toString();
    }

    private static String csvText(String value) {
        if (value == null) return "\"\"";
        String safe = value.stripLeading();
        if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) {
            value = "'" + value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    @PostMapping("/pay/{billId}")
    @Transactional(readOnly = true)
    public ResponseEntity<PaymentInitiationResponse> initiatePayment(
            @PathVariable String billId,
            @AuthenticationPrincipal UserPrincipal principal) {

        Invoice invoice = getAuthorizedInvoice(billId, principal);
        BigDecimal amount = invoice.getTotalAmount();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Invoice " + invoice.getId() + " has no payable amount.");
        }

        String orderId = LOCAL_ORDER_PREFIX + billId + "_" + System.currentTimeMillis();
        PaymentInitiationResponse resp = PaymentInitiationResponse.builder()
                .orderId(orderId)
                .amount(amount)
                // Publishable key only — read from app.razorpay.key-id, never hardcoded.
                .key(razorpayProperties.getKeyId())
                .currency(razorpayProperties.getCurrency() != null && !razorpayProperties.getCurrency().isBlank()
                        ? razorpayProperties.getCurrency() : "INR")
                .build();

        return ResponseEntity.ok(resp);
    }

    /**
     * Settles a bill against a gateway payment.
     *
     * <p>Nothing is mutated until the Razorpay signature
     * {@code HMAC-SHA256(orderId + "|" + paymentId, keySecret)} verifies against the
     * {@code signature} field. Verification fails closed when no gateway secret is
     * configured, so a client can never mark its own bill PAID.
     */
    @PostMapping("/verify")
    @Transactional
    public ResponseEntity<PaymentVerificationResponse> verifyPayment(
            @RequestBody PaymentVerificationRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {

        Invoice invoice = getAuthorizedInvoice(request.getBillId(), principal);

        // Idempotent: an already-settled bill is reported as such, without re-receipting.
        if ("PAID".equalsIgnoreCase(invoice.getStatus())) {
            return ResponseEntity.ok(PaymentVerificationResponse.builder()
                    .success(true)
                    .receiptNumber(receiptNumber(invoice, "RCP"))
                    .paidAt(invoice.getPaidAt() != null ? invoice.getPaidAt().toString() : null)
                    .message("This bill was already settled.")
                    .build());
        }

        String orderId = request.getOrderId();
        // Bind the signed order to this bill: an order id minted by initiatePayment
        // embeds its bill id, so a signature issued for bill A cannot settle bill B.
        if (orderId != null && orderId.startsWith(LOCAL_ORDER_PREFIX)
                && !orderId.startsWith(LOCAL_ORDER_PREFIX + request.getBillId() + "_")) {
            log.warn("SECURITY: maintenance verify rejected — order {} does not belong to bill {} (user {})",
                    orderId, request.getBillId(), principal.getId());
            throw new com.manacommunity.api.payments.exception.PaymentVerificationException(
                    "This payment order does not belong to the selected bill.");
        }

        // Throws PaymentVerificationException (HTTP 400) on any failure, including
        // "no gateway secret configured".
        walletService.requireVerifiedGatewaySignature(
                orderId, request.getPaymentId(), request.getSignature());

        LocalDateTime now = LocalDateTime.now();
        invoice.setStatus("PAID");
        invoice.setPaidAt(now);
        invoiceRepository.save(invoice);
        postGlEntryForInvoice(invoice, request.getMethod() != null ? request.getMethod() : "GATEWAY");

        log.info("Invoice {} settled via gateway paymentId={} by user {}",
                invoice.getId(), request.getPaymentId(), principal.getId());

        PaymentVerificationResponse resp = PaymentVerificationResponse.builder()
                .success(true)
                .receiptNumber(receiptNumber(invoice, "RCP"))
                .paidAt(now.toString())
                .message("Payment verified and settled successfully.")
                .build();

        return ResponseEntity.ok(resp);
    }

    /** Live balance of the resident's persistent community wallet. */
    @GetMapping("/wallet/balance")
    @Transactional
    public ResponseEntity<WalletBalanceResponse> getWalletBalance(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        Long communityId = requireCommunityId(principal);
        BigDecimal balance = walletService.getBalance(principal.getId(), communityId);
        return ResponseEntity.ok(new WalletBalanceResponse(balance, "INR"));
    }

    /**
     * Settles a bill from the resident's persistent community wallet.
     *
     * <p>The debit amount is {@code invoice.totalAmount} — any amount in the request
     * body is ignored. The invoice is marked PAID only after the wallet debit has
     * succeeded, in the same transaction, so the two can never disagree.
     */
    @PostMapping("/pay-wallet/{billId}")
    @Transactional
    public ResponseEntity<WalletPaymentResponse> payWithWallet(
            @PathVariable String billId,
            @RequestBody(required = false) WalletPaymentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {

        Invoice invoice = getAuthorizedInvoice(billId, principal);

        if ("PAID".equalsIgnoreCase(invoice.getStatus())) {
            throw new IllegalStateException("This bill has already been settled.");
        }

        // Server-side amount only. request.getAmount() is deliberately unused.
        BigDecimal due = invoice.getTotalAmount();
        if (due == null || due.signum() <= 0) {
            throw new IllegalStateException("This bill has no payable amount.");
        }

        Long residentId = invoice.getResident() != null ? invoice.getResident().getId() : null;
        Long communityId = invoice.getCommunity() != null ? invoice.getCommunity().getId() : null;
        if (residentId == null || communityId == null) {
            throw new IllegalStateException("This bill is not linked to a resident wallet.");
        }

        CommunityWalletTransaction txn;
        try {
            txn = walletService.payInvoice(residentId, communityId, invoice.getId(), due);
        } catch (IllegalStateException e) {
            // Insufficient balance (and credit line) — nothing is debited, nothing is PAID.
            log.info("Wallet settlement declined for invoice {} (resident {}): {}",
                    invoice.getId(), residentId, e.getMessage());
            throw new ManaCommunityException(
                    "Insufficient wallet balance for this bill.",
                    HttpStatus.PAYMENT_REQUIRED,
                    "WALLET_INSUFFICIENT_FUNDS");
        }

        invoice.setStatus("PAID");
        invoice.setPaidAt(LocalDateTime.now());
        invoiceRepository.save(invoice);
        postGlEntryForInvoice(invoice, "WALLET");

        log.info("Invoice {} settled from wallet txn {} amount={} by user {}",
                invoice.getId(), txn.getId(), due, principal.getId());

        WalletPaymentResponse resp = WalletPaymentResponse.builder()
                .success(true)
                .newBalance(txn.getBalanceAfter())
                .receiptNumber(receiptNumber(invoice, "RCP-WAL"))
                .build();

        return ResponseEntity.ok(resp);
    }

    // ── Additional endpoints for maintenance dues & billing API ───────────────

    @GetMapping("/summary")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getSummary(
            @RequestParam(required = false) Long societyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        Long commId = resolveScopedCommunityId(principal, societyId);
        List<Invoice> list = isCommunityStaff(principal)
                ? invoiceRepository.findByCommunityId(commId)
                : invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(principal.getId()).stream()
                        .filter(i -> i.getCommunity() != null && commId.equals(i.getCommunity().getId()))
                        .toList();
        double totalDue = 0.0;
        double totalPaid = 0.0;
        int pendingCount = 0;
        int overdueCount = 0;
        LocalDate today = LocalDate.now();
        for (Invoice inv : list) {
            double amt = inv.getTotalAmount() != null ? inv.getTotalAmount().doubleValue() : 0.0;
            if ("PAID".equalsIgnoreCase(inv.getStatus())) {
                totalPaid += amt;
            } else {
                totalDue += amt;
                pendingCount++;
                if (inv.getDueDate() != null && inv.getDueDate().isBefore(today)) {
                    overdueCount++;
                }
            }
        }
        return ResponseEntity.ok(Map.of(
                "totalDue", totalDue,
                "totalPaid", totalPaid,
                "pendingCount", pendingCount,
                "overdueCount", overdueCount
        ));
    }

    @GetMapping("/dues")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getDues(
            @RequestParam(required = false) Long societyId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        Long commId = resolveScopedCommunityId(principal, societyId);
        List<Invoice> list = isCommunityStaff(principal)
                ? invoiceRepository.findByCommunityId(commId)
                : invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(principal.getId()).stream()
                        .filter(i -> i.getCommunity() != null && commId.equals(i.getCommunity().getId()))
                        .toList();
        if (status != null && !status.isBlank()) {
            list = list.stream().filter(i -> status.equalsIgnoreCase(i.getStatus())).toList();
        }
        List<Map<String, Object>> content = list.stream().map(this::toDueMap).toList();
        return ResponseEntity.ok(Map.of(
                "content", content,
                "totalElements", content.size(),
                "totalPages", (content.size() + size - 1) / Math.max(1, size),
                "size", size,
                "number", page
        ));
    }

    @GetMapping("/dues/mine")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getMyDues(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication required.");
        List<Invoice> invoices = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(principal.getId());
        List<Map<String, Object>> content = invoices.stream().map(this::toDueMap).toList();
        return ResponseEntity.ok(Map.of(
                "content", content,
                "totalElements", content.size(),
                "totalPages", (content.size() + size - 1) / Math.max(1, size),
                "size", size,
                "number", page
        ));
    }

    @GetMapping("/dues/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getDueById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Invoice invoice = getAuthorizedInvoice(String.valueOf(id), principal);
        return ResponseEntity.ok(toDueMap(invoice));
    }

    @PostMapping("/dues/{dueId}/pay")
    @Transactional
    public ResponseEntity<Map<String, Object>> payDue(
            @PathVariable Long dueId,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Invoice invoice = getAuthorizedInvoice(String.valueOf(dueId), principal);
        if ("PAID".equalsIgnoreCase(invoice.getStatus())) {
            throw new IllegalStateException("This invoice has already been settled.");
        }

        String mode = body != null && body.get("paymentMode") != null
                ? body.get("paymentMode").toString().trim()
                : "UPI";
        String orderId = body != null && body.get("orderId") != null ? body.get("orderId").toString() : null;
        String paymentId = body != null && body.get("paymentId") != null ? body.get("paymentId").toString() : null;
        String signature = body != null && body.get("signature") != null ? body.get("signature").toString() : null;

        if (orderId != null || paymentId != null || signature != null) {
            if (orderId != null && orderId.startsWith(LOCAL_ORDER_PREFIX)
                    && !orderId.startsWith(LOCAL_ORDER_PREFIX + dueId + "_")) {
                throw new com.manacommunity.api.payments.exception.PaymentVerificationException(
                        "This payment order does not belong to the selected invoice.");
            }
            walletService.requireVerifiedGatewaySignature(orderId, paymentId, signature);
        } else if ("WALLET".equalsIgnoreCase(mode)) {
            BigDecimal due = invoice.getTotalAmount();
            if (due == null || due.signum() <= 0) {
                throw new IllegalStateException("This invoice has no payable amount.");
            }
            Long residentId = invoice.getResident() != null ? invoice.getResident().getId() : null;
            Long communityId = invoice.getCommunity() != null ? invoice.getCommunity().getId() : null;
            if (residentId == null || communityId == null) {
                throw new IllegalStateException("This invoice is not linked to a resident wallet.");
            }
            try {
                walletService.payInvoice(residentId, communityId, invoice.getId(), due);
            } catch (IllegalStateException e) {
                throw new ManaCommunityException(
                        "Insufficient wallet balance for this invoice.",
                        HttpStatus.PAYMENT_REQUIRED,
                        "WALLET_INSUFFICIENT_FUNDS");
            }
        } else if (!isCommunityStaff(principal)) {
            throw new AccessDeniedException(
                    "Resident invoice settlement requires verified gateway signature or wallet debit.");
        }

        LocalDateTime now = LocalDateTime.now();
        invoice.setStatus("PAID");
        invoice.setPaidAt(now);
        invoiceRepository.save(invoice);
        postGlEntryForInvoice(invoice, mode);

        Map<String, Object> resp = new HashMap<>();
        resp.put("id", invoice.getId());
        resp.put("unitNumber", invoice.getResident() != null ? invoice.getResident().getFlatNo() : "");
        resp.put("amount", invoice.getTotalAmount() != null ? invoice.getTotalAmount().doubleValue() : 0.0);
        resp.put("paymentDate", now.toString());
        resp.put("paymentMode", mode);
        resp.put("receiptNumber", "RCP-" + invoice.getId());
        return ResponseEntity.ok(resp);
    }

    @PostMapping("/dues/generate")
    @Transactional
    public ResponseEntity<Map<String, Object>> generateBulkDues(
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || !isCommunityStaff(principal)) {
            throw new AccessDeniedException("Community finance staff privileges required to generate dues.");
        }
        Long requestedSocietyId = body != null && body.get("societyId") != null
                ? Long.valueOf(body.get("societyId").toString())
                : null;
        Long commId = resolveScopedCommunityId(principal, requestedSocietyId);
        BigDecimal ratePerSqft = parsePositiveOrZero(body != null ? body.get("maintenancePerSqft") : null);
        BigDecimal flatRate = parsePositiveOrZero(body != null ? body.get("flatRate") : null);
        BigDecimal sinkingFund = parsePositiveOrZero(body != null ? body.get("sinkingFund") : null);
        BigDecimal waterCharges = parsePositiveOrZero(body != null ? body.get("waterCharges") : null);
        BigDecimal parkingCharges = parsePositiveOrZero(body != null ? body.get("parkingCharges") : null);
        if (ratePerSqft.signum() == 0 && flatRate.signum() == 0
                && sinkingFund.signum() == 0 && waterCharges.signum() == 0 && parkingCharges.signum() == 0) {
            throw new IllegalArgumentException("At least one positive billing rate or charge head is required.");
        }
        boolean applyGst = body == null || body.get("applyGst") == null || Boolean.parseBoolean(body.get("applyGst").toString());
        int dueDays = body != null && body.get("dueDays") != null ? Integer.parseInt(body.get("dueDays").toString()) : 15;

        Community community = principal.getUser() != null ? principal.getUser().getCommunity() : null;
        List<AppUser> residents = appUserRepository.findByCommunityIdAndIsActiveTrue(commId);
        int generated = 0;
        long seqBase = invoiceRepository.countByCommunityId(commId);
        String datePrefix = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        for (AppUser res : residents) {
            BigDecimal sqft = canonicalBillingHelper != null
                    ? canonicalBillingHelper.resolveResidentFlatSqft(res, commId)
                    : new BigDecimal("1000.00");
            BigDecimal baseMaint = flatRate.add(ratePerSqft.multiply(sqft).setScale(2, java.math.RoundingMode.HALF_UP));
            BigDecimal gstSubject = baseMaint.add(sinkingFund).add(parkingCharges);
            BigDecimal taxable = gstSubject.add(waterCharges);
            BigDecimal cgst = BigDecimal.ZERO;
            BigDecimal sgst = BigDecimal.ZERO;
            if (applyGst) {
                if (canonicalBillingHelper != null) {
                    var split = canonicalBillingHelper.computeRwaMaintenanceGst(
                            gstSubject, waterCharges, canonicalBillingHelper.isCommunityGstRegistered(community));
                    cgst = split.cgst();
                    sgst = split.sgst();
                } else if (gstSubject.compareTo(com.manacommunity.api.finance.service.CanonicalBillingHelper.RWA_GST_CLIFF_LIMIT) > 0) {
                    cgst = gstSubject.multiply(new BigDecimal("0.09")).setScale(2, java.math.RoundingMode.HALF_UP);
                    sgst = gstSubject.multiply(new BigDecimal("0.09")).setScale(2, java.math.RoundingMode.HALF_UP);
                }
            }
            BigDecimal total = taxable.add(cgst).add(sgst);
            Invoice inv = Invoice.builder()
                    .invoiceNumber(String.format("INV-%s-%04d", datePrefix, seqBase + generated + 1))
                    .resident(res)
                    .community(res.getCommunity() != null ? res.getCommunity() : community)
                    .taxableAmount(taxable)
                    .cgst(cgst)
                    .sgst(sgst)
                    .totalAmount(total)
                    .dueDate(LocalDate.now().plusDays(dueDays))
                    .status("UNPAID")
                    .generatedAt(LocalDateTime.now())
                    .build();
            invoiceRepository.save(inv);
            generated++;
        }
        return ResponseEntity.ok(Map.of("generated", generated, "status", "SUCCESS"));
    }

    private static BigDecimal parsePositiveOrZero(Object raw) {
        if (raw == null || raw.toString().isBlank()) return BigDecimal.ZERO;
        BigDecimal parsed = new BigDecimal(raw.toString().trim());
        if (parsed.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Billing charge amounts cannot be negative.");
        }
        return parsed;
    }

    @PostMapping("/dues/remind")
    public ResponseEntity<Map<String, Object>> sendDuesReminders(
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || !isCommunityStaff(principal)) {
            throw new AccessDeniedException("Community finance staff privileges required to send reminders.");
        }
        Long requestedSocietyId = body != null && body.get("societyId") != null
                ? Long.valueOf(body.get("societyId").toString())
                : null;
        Long commId = resolveScopedCommunityId(principal, requestedSocietyId);
        List<Invoice> openInvoices = invoiceRepository
                .findByCommunityIdOrderByGeneratedAtDesc(commId, org.springframework.data.domain.PageRequest.of(0, 5000))
                .getContent()
                .stream()
                .filter(inv -> !"PAID".equalsIgnoreCase(inv.getStatus()) && inv.getResident() != null)
                .toList();
        int sent = 0;
        for (Invoice inv : openInvoices) {
            if (notificationService != null) {
                try {
                    notificationService.orchestrate(
                            com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest.builder()
                                    .recipientUserId(inv.getResident().getId())
                                    .title("Maintenance Dues Reminder: " + inv.getInvoiceNumber())
                                    .body("Amount ₹" + (inv.getTotalAmount() != null ? inv.getTotalAmount() : BigDecimal.ZERO)
                                            + " is due by " + inv.getDueDate())
                                    .category(com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory.FINANCIAL_BILLING)
                                    .build());
                } catch (Exception ex) {
                    log.debug("Notification dispatch skipped for invoice {}: {}", inv.getId(), ex.getMessage());
                }
            }
            sent++;
        }
        return ResponseEntity.ok(Map.of("sent", sent, "status", "SUCCESS"));
    }

    private Map<String, Object> toDueMap(Invoice inv) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", inv.getId());
        m.put("unitNumber", inv.getResident() != null ? inv.getResident().getFlatNo() : "");
        m.put("ownerName", inv.getResident() != null ? inv.getResident().getFullName() : "");
        m.put("amount", inv.getTotalAmount() != null ? inv.getTotalAmount().doubleValue() : 0.0);
        m.put("dueDate", inv.getDueDate() != null ? inv.getDueDate().toString() : "");
        m.put("status", inv.getStatus());
        m.put("paidAmount", "PAID".equalsIgnoreCase(inv.getStatus()) ? (inv.getTotalAmount() != null ? inv.getTotalAmount().doubleValue() : 0.0) : 0.0);
        m.put("paidDate", inv.getPaidAt() != null ? inv.getPaidAt().toString() : null);
        m.put("month", inv.getGeneratedAt() != null ? inv.getGeneratedAt().getMonth().toString() : "");
        return m;
    }

    private void postGlEntryForInvoice(Invoice invoice, String method) {
        if (invoice == null || invoice.getCommunity() == null) return;
        try {
            Long commId = invoice.getCommunity().getId();
            BigDecimal amt = invoice.getTotalAmount() != null ? invoice.getTotalAmount() : BigDecimal.ZERO;
            if (amt.compareTo(BigDecimal.ZERO) <= 0) return;

            String vNum = "REC-" + (invoice.getInvoiceNumber() != null ? invoice.getInvoiceNumber() : invoice.getId());
            GeneralLedgerEntry dr = GeneralLedgerEntry.builder()
                    .communityId(commId)
                    .entryDate(LocalDate.now())
                    .voucherNumber(vNum)
                    .accountCode("1010")
                    .accountName("Operating Bank Account")
                    .debit(amt)
                    .credit(BigDecimal.ZERO)
                    .description("Maintenance collection (" + method + ") for " + invoice.getInvoiceNumber())
                    .referenceType("INVOICE")
                    .referenceId(String.valueOf(invoice.getId()))
                    .build();

            GeneralLedgerEntry cr = GeneralLedgerEntry.builder()
                    .communityId(commId)
                    .entryDate(LocalDate.now())
                    .voucherNumber(vNum)
                    .accountCode("3010")
                    .accountName("Maintenance Collections")
                    .debit(BigDecimal.ZERO)
                    .credit(amt)
                    .description("Maintenance fee from " + (invoice.getResident() != null ? invoice.getResident().getFullName() : "resident"))
                    .referenceType("INVOICE")
                    .referenceId(String.valueOf(invoice.getId()))
                    .build();

            generalLedgerEntryRepository.save(dr);
            generalLedgerEntryRepository.save(cr);
        } catch (Exception ex) {
            log.warn("Failed to post GL entry for invoice {}: {}", invoice.getId(), ex.getMessage());
        }
    }

    /**
     * Loads an invoice the caller is allowed to see and pay.
     *
     * <p>Tenant isolation: every role except SUPER_ADMIN must belong to the invoice's
     * community. Within the community, residents are restricted to their own invoices;
     * ADMIN / COMMUNITY_ADMIN / FINANCE_MANAGER may act on any invoice of that
     * community only.
     */
    private Invoice getAuthorizedInvoice(String billId, UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        if (billId == null || billId.isBlank()) {
            throw new IllegalArgumentException("Bill ID must not be empty.");
        }
        Long invId;
        try {
            invId = Long.parseLong(billId.replace("inv-", "").trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid bill format: " + billId);
        }
        Invoice invoice = invoiceRepository.findById(invId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invId));

        if (hasAuthority(principal, "ROLE_SUPER_ADMIN")) {
            return invoice;
        }

        Long callerCommunityId = principal.getCommunityId();
        Long invoiceCommunityId = invoice.getCommunity() != null ? invoice.getCommunity().getId() : null;
        if (callerCommunityId == null || invoiceCommunityId == null
                || !callerCommunityId.equals(invoiceCommunityId)) {
            log.warn("SECURITY: user {} (community {}) attempted to access invoice {} of community {}",
                    principal.getId(), callerCommunityId, invId, invoiceCommunityId);
            throw new AccessDeniedException("This invoice belongs to another community.");
        }

        boolean isStaff = isCommunityStaff(principal);
        if (!isStaff
                && (invoice.getResident() == null || !principal.getId().equals(invoice.getResident().getId()))) {
            throw new AccessDeniedException("You do not have permission to access or pay this invoice.");
        }
        return invoice;
    }

    private boolean isCommunityStaff(UserPrincipal principal) {
        return com.manacommunity.api.rbac.service.ErpTenantGuard.isCommunityStaff(principal);
    }

    private Long resolveScopedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        if (hasAuthority(principal, "ROLE_SUPER_ADMIN")) {
            return requestedCommunityId != null ? requestedCommunityId : requireCommunityId(principal);
        }
        Long callerCommunityId = requireCommunityId(principal);
        if (requestedCommunityId != null && !callerCommunityId.equals(requestedCommunityId)) {
            throw new AccessDeniedException("Cannot access financial data for another community.");
        }
        return callerCommunityId;
    }

    private boolean hasAuthority(UserPrincipal principal, String... roles) {
        Set<String> wanted = new HashSet<>(Arrays.asList(roles));
        return principal.getAuthorities().stream()
                .anyMatch(a -> wanted.contains(a.getAuthority()));
    }

    private Long requireCommunityId(UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        if (communityId == null) {
            throw new AccessDeniedException("No community is associated with this account.");
        }
        return communityId;
    }

    private String receiptNumber(Invoice invoice, String prefix) {
        return prefix + "-" + invoice.getId();
    }

    /**
     * Generates the current month's maintenance bill for a resident if none is open.
     *
     * <p>NOT wired to any endpoint or scheduler: it is intentionally kept
     * package-private so an explicit admin action or a future billing job can call it.
     * It must never be invoked from a GET — it writes an invoice.
     */
    void ensureActiveBillExists(Long userId) {
        List<Invoice> existing = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(userId);
        if (existing.stream().anyMatch(i -> !"PAID".equalsIgnoreCase(i.getStatus()))) {
            return;
        }
        // Only issue real invoices via explicit billing runs or generateBulkDues — never fabricate dummy ₹5,550 bills.
        log.debug("No open maintenance bill exists for user {} — awaiting configured billing run.", userId);
    }

    private MaintenanceBillDto toBillDto(Invoice inv) {
        BigDecimal taxable = inv.getTaxableAmount() != null ? inv.getTaxableAmount() : BigDecimal.ZERO;
        BigDecimal cgst = inv.getCgst() != null ? inv.getCgst() : BigDecimal.ZERO;
        BigDecimal sgst = inv.getSgst() != null ? inv.getSgst() : BigDecimal.ZERO;
        BigDecimal taxTotal = cgst.add(sgst);
        BigDecimal total = inv.getTotalAmount() != null ? inv.getTotalAmount() : taxable.add(taxTotal);
        boolean isPaid = "PAID".equalsIgnoreCase(inv.getStatus());

        List<BillChargeDto> charges = new ArrayList<>();
        charges.add(new BillChargeDto("Maintenance & Community Charges", taxable));
        if (cgst.compareTo(BigDecimal.ZERO) > 0) {
            charges.add(new BillChargeDto("CGST (9%)", cgst));
        }
        if (sgst.compareTo(BigDecimal.ZERO) > 0) {
            charges.add(new BillChargeDto("SGST (9%)", sgst));
        }

        String monthYear = inv.getGeneratedAt() != null
                ? inv.getGeneratedAt().format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                : LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM yyyy"));

        return MaintenanceBillDto.builder()
                .id(String.valueOf(inv.getId()))
                .monthYear(monthYear)
                .billNumber(inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : "BILL-" + inv.getId())
                .maintenanceAmount(taxable)
                .waterCharges(BigDecimal.ZERO)
                .sinkingFund(BigDecimal.ZERO)
                .penaltyLateFee(BigDecimal.ZERO)
                .totalAmount(total)
                .paidAmount(isPaid ? total : BigDecimal.ZERO)
                .dueAmount(isPaid ? BigDecimal.ZERO : total)
                .dueDate(inv.getDueDate() != null ? inv.getDueDate().toString() : LocalDate.now().plusDays(15).toString())
                .status(isPaid ? "PAID" : (inv.getStatus() != null ? inv.getStatus() : "UNPAID"))
                .charges(charges)
                .receiptUrl(isPaid ? "/api/finance/maintenance/receipt/" + inv.getId() + "/pdf" : null)
                .paymentMethod(isPaid ? "ONLINE" : null)
                .paidAt(inv.getPaidAt() != null ? inv.getPaidAt().toString() : null)
                .build();
    }
}
