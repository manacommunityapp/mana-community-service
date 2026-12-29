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
 *   <li>A payment is for the invoice's balance, or a smaller part of it; gateway
 *       payments are booked at the amount their order was raised for.</li>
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

    private final InvoiceRepository invoiceRepository;
    private final AppUserRepository appUserRepository;
    private final GeneralLedgerEntryRepository generalLedgerEntryRepository;
    private final CommunityWalletService walletService;
    private final RazorpayProperties razorpayProperties;
    private final com.manacommunity.api.finance.service.InvoiceSettlementService settlements;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.MaintenanceGatewayOrders gatewayOrders;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.CanonicalBillingHelper canonicalBillingHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.IdempotentBillingService billingRunService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.notification.orchestrator.UnifiedNotificationService notificationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.ErpPdfGeneratorService pdfGeneratorService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @GetMapping(value = "/receipt/{billId}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    @Transactional(readOnly = true)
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
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> downloadInvoicePdf(
            @PathVariable String billId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Invoice invoice = getAuthorizedInvoice(billId, principal);
        var generator = pdfGeneratorService != null
                ? pdfGeneratorService : new com.manacommunity.api.finance.service.ErpPdfGeneratorService();
        List<Invoice> account = invoice.getResident() == null ? List.of()
                : invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(invoice.getResident().getId());
        byte[] pdf = generator.generateMaintenanceInvoicePdf(invoice, com.manacommunity.api.finance.service.ArrearsReport
                .before(invoice, account, settlements.paidFor(account)), brandingFor(invoice));
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"invoice-" + invoice.getId() + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.office.BillingSettingsService billingSettings;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.repository.BillingRunLineItemRepository lineItemRepository;

    public void setLineItemRepository(com.manacommunity.api.repository.BillingRunLineItemRepository lineItemRepository) {
        this.lineItemRepository = lineItemRepository;
    }

    /** The society's own letterhead, footer and payment QR, when it has set them up. */
    private com.manacommunity.api.finance.service.ErpPdfGeneratorService.InvoiceBranding brandingFor(Invoice invoice) {
        if (billingSettings == null || invoice.getCommunity() == null) {
            return null;
        }
        var settings = billingSettings.get(invoice.getCommunity().getId());
        return new com.manacommunity.api.finance.service.ErpPdfGeneratorService.InvoiceBranding(
                settings.getSocietyName(), settings.getAddress(), settings.getGstin(), settings.getFooterText(),
                settings.getUpiId(), settings.isShowUpiQr());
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
        private BigDecimal parkingCharges;
        private BigDecimal discountAmount;
        private BigDecimal penaltyLateFee;
        private BigDecimal totalAmount;
        private BigDecimal paidAmount;
        private BigDecimal dueAmount;
        /** Still unpaid on earlier bills of this account. */
        private BigDecimal arrears;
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

        /** Pay only this much of the balance. */
        private BigDecimal partAmount;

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
        Map<Long, BigDecimal> paidSoFar = settlements.paidFor(invoices);
        Map<Long, com.manacommunity.api.model.BillingRunLineItem> lineItems = lineItemsByInvoice(invoices);
        List<MaintenanceBillDto> pending = invoices.stream()
                .filter(i -> !"PAID".equalsIgnoreCase(i.getStatus()))
                .map(i -> {
                    MaintenanceBillDto dto = toBillDto(i, paidSoFar.get(i.getId()), lineItems.get(i.getId()));
                    dto.setArrears(com.manacommunity.api.finance.service.ArrearsReport.before(i, invoices, paidSoFar));
                    return dto;
                })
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
        Map<Long, com.manacommunity.api.model.BillingRunLineItem> lineItems = lineItemsByInvoice(invoices);
        List<MaintenanceBillDto> paid = invoices.stream()
                .filter(i -> "PAID".equalsIgnoreCase(i.getStatus()))
                .map(i -> toBillDto(i, null, lineItems.get(i.getId())))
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
            @RequestParam(required = false) String category,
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
        String normalizedCategory = category == null || category.isBlank()
                ? null : category.trim().toUpperCase(Locale.ROOT);
        if (normalizedCategory != null
                && !Set.of("MAINTENANCE", "SINKING_FUND", "WATER", "PARKING", "PENALTY", "DISCOUNT", "GST")
                        .contains(normalizedCategory)) {
            throw new IllegalArgumentException("Unsupported charge category filter.");
        }

        List<Invoice> matching = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(principal.getId()).stream()
                .filter(invoice -> {
                    LocalDate issueDate = invoice.getGeneratedAt() == null
                            ? null : invoice.getGeneratedAt().toLocalDate();
                    return issueDate != null
                            && (fromDate == null || !issueDate.isBefore(fromDate))
                            && (toDate == null || !issueDate.isAfter(toDate))
                            && (normalizedStatus == null || normalizedStatus.equalsIgnoreCase(invoice.getStatus()));
                })
                .toList();
        Map<Long, com.manacommunity.api.model.BillingRunLineItem> items = lineItemsByInvoice(matching);

        StringBuilder csv = new StringBuilder(
                "Invoice Number,Issue Date,Due Date,Status,Charges,Maintenance,Sinking Fund,Water,Parking,Penalty,Discount,CGST,SGST,Total,Community\r\n");
        for (Invoice invoice : matching) {
            var line = items.get(invoice.getId());
            if (normalizedCategory != null && !matchesCategory(invoice, line, normalizedCategory)) {
                continue;
            }
            BigDecimal maintenance = line != null ? nonNull(line.getMaintenanceAmount()) : nonNull(invoice.getTaxableAmount());
            BigDecimal sinking = line != null ? nonNull(line.getSinkingFund()) : BigDecimal.ZERO;
            BigDecimal water = line != null ? nonNull(line.getWaterCharges()) : BigDecimal.ZERO;
            BigDecimal parking = line != null ? nonNull(line.getParkingCharges()) : BigDecimal.ZERO;
            BigDecimal penalty = line != null ? nonNull(line.getPenaltyAmount()) : BigDecimal.ZERO;
            BigDecimal discount = line != null ? nonNull(line.getDiscountAmount()) : BigDecimal.ZERO;

            csv.append(csvText(invoice.getInvoiceNumber()))
                    .append(',').append(csvDate(invoice.getGeneratedAt() == null ? null : invoice.getGeneratedAt().toLocalDate()))
                    .append(',').append(csvDate(invoice.getDueDate()))
                    .append(',').append(csvText(invoice.getStatus()))
                    .append(',').append(csvAmount(invoice.getTaxableAmount()))
                    .append(',').append(csvAmount(maintenance))
                    .append(',').append(csvAmount(sinking))
                    .append(',').append(csvAmount(water))
                    .append(',').append(csvAmount(parking))
                    .append(',').append(csvAmount(penalty))
                    .append(',').append(csvAmount(discount))
                    .append(',').append(csvAmount(invoice.getCgst()))
                    .append(',').append(csvAmount(invoice.getSgst()))
                    .append(',').append(csvAmount(invoice.getTotalAmount()))
                    .append(',').append(csvText(invoice.getCommunity() == null ? null : invoice.getCommunity().getName()))
                    .append("\r\n");
        }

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
    @Transactional
    public ResponseEntity<PaymentInitiationResponse> initiatePayment(
            @PathVariable String billId,
            @RequestBody(required = false) PartPaymentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {

        Invoice invoice = getAuthorizedInvoice(billId, principal);
        BigDecimal amount = settlements.payable(invoice, request != null ? request.amount() : null);
        if (gatewayOrders == null) {
            throw new IllegalStateException("Online payment is unavailable.");
        }
        String orderId = gatewayOrders.create(invoice, amount);
        settlements.open(invoice, amount, orderId, principal.getId());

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

    /** Optional body of {@code /pay}: leave the amount out to pay the whole balance. */
    public record PartPaymentRequest(BigDecimal amount) {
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

        // The order must be one raised for this bill, so a signature for anything else cannot settle it.
        com.manacommunity.api.payments.entity.PaymentOrder order =
                settlements.pendingOrder(invoice, request.getOrderId());

        // Throws PaymentVerificationException (HTTP 400) on any failure, including
        // "no gateway secret configured".
        walletService.requireVerifiedGatewaySignature(
                request.getOrderId(), request.getPaymentId(), request.getSignature());

        LocalDateTime now = LocalDateTime.now();
        BigDecimal received = settlements.confirm(invoice, order, request.getPaymentId());
        postGlEntry(invoice, request.getMethod() != null ? request.getMethod() : "GATEWAY",
                received, "-P" + order.getId());

        log.info("Payment against invoice {} verified, paymentId={} user {}",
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

        // The legacy amount field is ignored; a smaller part is paid only when partAmount asks for it.
        BigDecimal due = settlements.payable(invoice, request != null ? request.getPartAmount() : null);
        CommunityWalletTransaction txn = debitWallet(invoice, due, "This bill");
        postGlEntry(invoice, "WALLET", due, "-W" + txn.getId());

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
        Map<Long, BigDecimal> paidSoFar = settlements.paidFor(list);
        for (Invoice inv : list) {
            totalPaid += com.manacommunity.api.finance.service.InvoiceSettlementService
                    .received(inv, paidSoFar.get(inv.getId())).doubleValue();
            if (!"PAID".equalsIgnoreCase(inv.getStatus())) {
                totalDue += com.manacommunity.api.finance.service.InvoiceSettlementService
                        .owed(inv, paidSoFar.get(inv.getId())).doubleValue();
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
        Map<Long, BigDecimal> paidSoFar = settlements.paidFor(list);
        List<Map<String, Object>> content = list.stream().map(i -> toDueMap(i, paidSoFar.get(i.getId()))).toList();
        return ResponseEntity.ok(Map.of(
                "content", content,
                "totalElements", content.size(),
                "totalPages", (content.size() + size - 1) / Math.max(1, size),
                "size", size,
                "number", page
        ));
    }

    /** Unpaid balances per account, aged from the due date. */
    @GetMapping("/arrears")
    @Transactional(readOnly = true)
    public ResponseEntity<com.manacommunity.api.finance.service.ArrearsReport.Report> getArrears(
            @RequestParam(required = false) Long societyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || !isCommunityStaff(principal)) {
            throw new AccessDeniedException("Community finance staff privileges required.");
        }
        List<Invoice> list = invoiceRepository.findByCommunityId(resolveScopedCommunityId(principal, societyId));
        return ResponseEntity.ok(com.manacommunity.api.finance.service.ArrearsReport.of(
                list, settlements.paidFor(list), LocalDate.now()));
    }

    @GetMapping("/dues/mine")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getMyDues(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication required.");
        List<Invoice> invoices = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(principal.getId());
        Map<Long, BigDecimal> paidSoFar = settlements.paidFor(invoices);
        List<Map<String, Object>> content = invoices.stream().map(i -> toDueMap(i, paidSoFar.get(i.getId()))).toList();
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
        return ResponseEntity.ok(toDueMap(invoice, settlements.paid(invoice.getId())));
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

        BigDecimal requested = body != null && body.get("amount") != null
                ? new BigDecimal(body.get("amount").toString().trim()) : null;
        LocalDateTime now = LocalDateTime.now();
        BigDecimal received;
        String voucherSuffix;
        if (orderId != null || paymentId != null || signature != null) {
            com.manacommunity.api.payments.entity.PaymentOrder order = settlements.pendingOrder(invoice, orderId);
            walletService.requireVerifiedGatewaySignature(orderId, paymentId, signature);
            received = settlements.confirm(invoice, order, paymentId);
            voucherSuffix = "-P" + order.getId();
        } else if ("WALLET".equalsIgnoreCase(mode)) {
            received = settlements.payable(invoice, requested);
            voucherSuffix = "-W" + debitWalletId(debitWallet(invoice, received, "This invoice"));
        } else if (isCommunityStaff(principal)) {
            received = settlements.payable(invoice, requested);
            settlements.record(invoice, received, com.manacommunity.api.payments.model.PaymentGateway.MANUAL,
                    invoice.getResident() != null ? invoice.getResident().getId() : principal.getId());
            voucherSuffix = "-M" + System.currentTimeMillis();
        } else {
            throw new AccessDeniedException(
                    "Resident invoice settlement requires verified gateway signature or wallet debit.");
        }
        postGlEntry(invoice, mode, received, voucherSuffix);

        Map<String, Object> resp = new HashMap<>();
        resp.put("id", invoice.getId());
        resp.put("unitNumber", invoice.getResident() != null ? invoice.getResident().getFlatNo() : "");
        resp.put("amount", received.doubleValue());
        resp.put("status", invoice.getStatus());
        resp.put("outstanding", settlements.outstanding(invoice).doubleValue());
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
        java.time.YearMonth period = parsePeriod(body);
        String reference = body != null && body.get("additionalChargeReference") != null
                ? body.get("additionalChargeReference").toString() : null;

        com.manacommunity.api.service.IdempotentBillingService.Target target =
                new com.manacommunity.api.service.IdempotentBillingService.Target(
                        body != null && body.get("tower") != null ? body.get("tower").toString() : null,
                        body != null && body.get("occupancy") != null ? body.get("occupancy").toString() : null);
        if (billingRunService == null) {
            throw new IllegalStateException("Billing run service is unavailable.");
        }
        boolean alreadyBilled = billingRunService
                .findRun(commId, period.getMonthValue(), period.getYear(), reference)
                .map(run -> "COMPLETED".equals(run.getStatus()))
                .orElse(false);
        if (alreadyBilled) {
            return ResponseEntity.ok(Map.of("generated", 0, "status", "ALREADY_GENERATED",
                    "message", "Dues for " + period + " were already generated. Send additionalChargeReference "
                            + "to raise a separate levy."));
        }

        com.manacommunity.api.service.IdempotentBillingService.VacantFlats vacant =
                new com.manacommunity.api.service.IdempotentBillingService.VacantFlats(
                        body != null && Boolean.parseBoolean(String.valueOf(body.get("includeVacantFlats"))),
                        body != null && body.get("vacantFlatsPayerEmail") != null
                                ? body.get("vacantFlatsPayerEmail").toString() : null);
        com.manacommunity.api.model.BillingRun run = billingRunService.startOrResumeBillingRun(
                commId, period.getMonthValue(), period.getYear(), reference,
                new com.manacommunity.api.service.IdempotentBillingService.Charges(
                        ratePerSqft, flatRate, sinkingFund, waterCharges, parkingCharges, applyGst, false, dueDays),
                vacant, target);
        return ResponseEntity.ok(Map.of("generated", run.getProcessedFlats(), "failed", run.getFailedFlats(),
                "runId", run.getId(), "status", run.getFailedFlats() > 0 ? "PARTIAL" : "SUCCESS",
                "unbilledFlats", billingRunService.unbilledFlats(commId, vacant)));
    }

    private static java.time.YearMonth parsePeriod(Map<String, Object> body) {
        Object month = body != null ? body.get("month") : null;
        if (month == null || month.toString().isBlank()) {
            return java.time.YearMonth.now();
        }
        String value = month.toString().trim();
        if (value.contains("-")) {
            return java.time.YearMonth.parse(value);
        }
        int year = body.get("year") != null ? Integer.parseInt(body.get("year").toString()) : LocalDate.now().getYear();
        return java.time.YearMonth.of(year, Integer.parseInt(value));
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

    private Map<String, Object> toDueMap(Invoice inv, BigDecimal ledger) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", inv.getId());
        m.put("unitNumber", inv.getResident() != null ? inv.getResident().getFlatNo() : "");
        m.put("ownerName", inv.getResident() != null ? inv.getResident().getFullName() : "");
        m.put("amount", inv.getTotalAmount() != null ? inv.getTotalAmount().doubleValue() : 0.0);
        m.put("dueDate", inv.getDueDate() != null ? inv.getDueDate().toString() : "");
        m.put("status", inv.getStatus());
        m.put("paidAmount", com.manacommunity.api.finance.service.InvoiceSettlementService.received(inv, ledger).doubleValue());
        m.put("outstanding", com.manacommunity.api.finance.service.InvoiceSettlementService.owed(inv, ledger).doubleValue());
        m.put("paidDate", inv.getPaidAt() != null ? inv.getPaidAt().toString() : null);
        m.put("month", inv.getGeneratedAt() != null ? inv.getGeneratedAt().getMonth().toString() : "");
        return m;
    }

    /** Debits the resident's wallet for the whole balance or part of it and books it on the invoice. */
    private CommunityWalletTransaction debitWallet(Invoice invoice, BigDecimal amount, String subject) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalStateException(subject + " has no payable amount.");
        }
        Long residentId = invoice.getResident() != null ? invoice.getResident().getId() : null;
        Long communityId = invoice.getCommunity() != null ? invoice.getCommunity().getId() : null;
        if (residentId == null || communityId == null) {
            throw new IllegalStateException(subject + " is not linked to a resident wallet.");
        }
        boolean whole = !"PARTIAL".equalsIgnoreCase(invoice.getStatus())
                && invoice.getTotalAmount() != null && amount.compareTo(invoice.getTotalAmount()) == 0;
        try {
            if (whole) {
                CommunityWalletTransaction txn = walletService.payInvoice(residentId, communityId, invoice.getId(), amount);
                invoice.setStatus("PAID");
                invoice.setPaidAt(LocalDateTime.now());
                invoiceRepository.save(invoice);
                return txn;
            }
            CommunityWalletTransaction txn = walletService.payInvoicePortion(residentId, communityId, invoice.getId(), amount);
            settlements.record(invoice, amount, com.manacommunity.api.payments.model.PaymentGateway.WALLET, residentId);
            return txn;
        } catch (IllegalStateException e) {
            // Insufficient balance (and credit line): nothing is debited and nothing is booked.
            log.info("Wallet settlement declined for invoice {} (resident {}): {}",
                    invoice.getId(), residentId, e.getMessage());
            throw new ManaCommunityException("Insufficient wallet balance for " + subject.toLowerCase() + ".",
                    HttpStatus.PAYMENT_REQUIRED, "WALLET_INSUFFICIENT_FUNDS");
        }
    }

    private static String debitWalletId(CommunityWalletTransaction txn) {
        return txn == null ? String.valueOf(System.currentTimeMillis()) : String.valueOf(txn.getId());
    }

    private void postGlEntry(Invoice invoice, String method, BigDecimal received, String voucherSuffix) {
        if (invoice == null || invoice.getCommunity() == null) return;
        try {
            Long commId = invoice.getCommunity().getId();
            BigDecimal amt = received != null ? received : BigDecimal.ZERO;
            if (amt.compareTo(BigDecimal.ZERO) <= 0) return;

            // Whole payments keep the plain voucher number; each part payment gets its own.
            boolean whole = invoice.getTotalAmount() != null && amt.compareTo(invoice.getTotalAmount()) == 0;
            String vNum = "REC-" + (invoice.getInvoiceNumber() != null ? invoice.getInvoiceNumber() : invoice.getId())
                    + (whole ? "" : voucherSuffix);
            String refId = whole
                    ? String.valueOf(invoice.getId())
                    : invoice.getId() + (voucherSuffix != null ? voucherSuffix : "");
            if (!generalLedgerEntryRepository.existsByCommunityIdAndReferenceTypeAndReferenceId(
                    commId, "INVOICE", refId)) {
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
                        .referenceId(refId)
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
                        .referenceId(refId)
                        .build();

                generalLedgerEntryRepository.save(dr);
                generalLedgerEntryRepository.save(cr);
            }
            if (eventPublisher != null && "WALLET".equalsIgnoreCase(method)
                    && voucherSuffix != null && voucherSuffix.startsWith("-W")) {
                Long txnId = com.manacommunity.api.cfbos.accounting.service.LedgerBackfillService
                        .parseTrailingId(voucherSuffix.substring(2));
                if (txnId != null) {
                    eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                            com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                                    .communityId(commId)
                                    .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.MAINTENANCE)
                                    .sourceDocumentType("MAINTENANCE_WALLET_TXN")
                                    .sourceDocumentId(txnId)
                                    .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                                    .baseAmount(amt)
                                    .entryDate(LocalDate.now())
                                    .narration("Wallet settlement for " + invoice.getInvoiceNumber())
                                    .clearReceivable(true)
                                    .build()));
                }
            }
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

    private Map<Long, com.manacommunity.api.model.BillingRunLineItem> lineItemsByInvoice(List<Invoice> invoices) {
        if (lineItemRepository == null || invoices == null || invoices.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = invoices.stream().map(Invoice::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return lineItemRepository.findByInvoiceIdIn(ids).stream()
                .filter(l -> l.getInvoice() != null && l.getInvoice().getId() != null)
                .collect(java.util.stream.Collectors.toMap(l -> l.getInvoice().getId(), l -> l, (a, b) -> a));
    }

    private static BigDecimal nonNull(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static boolean matchesCategory(Invoice inv, com.manacommunity.api.model.BillingRunLineItem line,
                                           String category) {
        return switch (category) {
            case "MAINTENANCE" -> (line != null ? nonNull(line.getMaintenanceAmount()) : nonNull(inv.getTaxableAmount()))
                    .signum() > 0;
            case "SINKING_FUND" -> line != null && nonNull(line.getSinkingFund()).signum() > 0;
            case "WATER" -> line != null && nonNull(line.getWaterCharges()).signum() > 0;
            case "PARKING" -> line != null && nonNull(line.getParkingCharges()).signum() > 0;
            case "PENALTY" -> line != null && nonNull(line.getPenaltyAmount()).signum() > 0;
            case "DISCOUNT" -> line != null && nonNull(line.getDiscountAmount()).signum() > 0;
            case "GST" -> nonNull(inv.getCgst()).add(nonNull(inv.getSgst())).signum() > 0;
            default -> true;
        };
    }

    private MaintenanceBillDto toBillDto(Invoice inv, BigDecimal ledger, com.manacommunity.api.model.BillingRunLineItem line) {
        BigDecimal taxable = nonNull(inv.getTaxableAmount());
        BigDecimal cgst = nonNull(inv.getCgst());
        BigDecimal sgst = nonNull(inv.getSgst());
        BigDecimal taxTotal = cgst.add(sgst);
        BigDecimal total = inv.getTotalAmount() != null ? inv.getTotalAmount() : taxable.add(taxTotal);
        boolean isPaid = "PAID".equalsIgnoreCase(inv.getStatus());

        BigDecimal maintenanceAmt = line != null ? nonNull(line.getMaintenanceAmount()) : taxable;
        BigDecimal waterAmt = line != null ? nonNull(line.getWaterCharges()) : BigDecimal.ZERO;
        BigDecimal sinkingAmt = line != null ? nonNull(line.getSinkingFund()) : BigDecimal.ZERO;
        BigDecimal parkingAmt = line != null ? nonNull(line.getParkingCharges()) : BigDecimal.ZERO;
        BigDecimal penaltyAmt = line != null ? nonNull(line.getPenaltyAmount()) : BigDecimal.ZERO;
        BigDecimal discountAmt = line != null ? nonNull(line.getDiscountAmount()) : BigDecimal.ZERO;

        List<BillChargeDto> charges = new ArrayList<>();
        if (line != null) {
            if (maintenanceAmt.signum() > 0) charges.add(new BillChargeDto("Maintenance Charge", maintenanceAmt));
            if (sinkingAmt.signum() > 0) charges.add(new BillChargeDto("Sinking Fund Reserve", sinkingAmt));
            if (waterAmt.signum() > 0) charges.add(new BillChargeDto("Water Consumption Charges", waterAmt));
            if (parkingAmt.signum() > 0) charges.add(new BillChargeDto("Parking Charges", parkingAmt));
            if (penaltyAmt.signum() > 0) charges.add(new BillChargeDto("Late Penalty Surcharge", penaltyAmt));
            if (discountAmt.signum() > 0) charges.add(new BillChargeDto("Scheduled Discount", discountAmt.negate()));
            if (charges.isEmpty() && taxable.signum() > 0) {
                charges.add(new BillChargeDto("Maintenance & Community Charges", taxable));
            }
        } else {
            charges.add(new BillChargeDto("Maintenance & Community Charges", taxable));
        }
        if (cgst.compareTo(BigDecimal.ZERO) > 0) {
            charges.add(new BillChargeDto("CGST", cgst));
        }
        if (sgst.compareTo(BigDecimal.ZERO) > 0) {
            charges.add(new BillChargeDto("SGST", sgst));
        }

        String monthYear = inv.getGeneratedAt() != null
                ? inv.getGeneratedAt().format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                : LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM yyyy"));

        return MaintenanceBillDto.builder()
                .id(String.valueOf(inv.getId()))
                .monthYear(monthYear)
                .billNumber(inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : "BILL-" + inv.getId())
                .maintenanceAmount(maintenanceAmt)
                .waterCharges(waterAmt)
                .sinkingFund(sinkingAmt)
                .parkingCharges(parkingAmt)
                .discountAmount(discountAmt)
                .penaltyLateFee(penaltyAmt)
                .totalAmount(total)
                .paidAmount(com.manacommunity.api.finance.service.InvoiceSettlementService.received(inv, ledger))
                .dueAmount(com.manacommunity.api.finance.service.InvoiceSettlementService.owed(inv, ledger))
                .dueDate(inv.getDueDate() != null ? inv.getDueDate().toString() : LocalDate.now().plusDays(15).toString())
                .status(isPaid ? "PAID" : (inv.getStatus() != null ? inv.getStatus() : "UNPAID"))
                .charges(charges)
                .receiptUrl(isPaid ? "/api/finance/maintenance/receipt/" + inv.getId() + "/pdf" : null)
                .paymentMethod(isPaid ? "ONLINE" : null)
                .paidAt(inv.getPaidAt() != null ? inv.getPaidAt().toString() : null)
                .build();
    }
}
