package com.manacommunity.api.controller;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.dto.ResidentInvoiceResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.service.BillingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Billing endpoints: resident invoices (generated from approved expenses) and the
 * GST preview. Expense CRUD/approval lives in its own {@code /api/expenses} module
 * ({@link ExpenseController} / {@code ExpenseService}); approving an expense there
 * triggers {@link BillingService#batchGenerateInvoices} to fan out these invoices.
 */
@RestController
@RequestMapping("/api/billing")
public class BillingController {

    private static final int MAX_PAGE_SIZE = 50;

    public record BulkBillingRequest(
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal maintenancePerSqft,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal sinkingFund,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal waterChargesPerUnit,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal dgCharges,
            Boolean applyGst,
            @Min(1) @Max(365) Integer dueInDays,
            @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String billingMonth) {}

    private final InvoiceRepository invoiceRepository;
    private final BillingService billingService;
    private final LoggedInUserService loggedInUserService;
    private final AppUserRepository appUserRepository;
    private final CommunityRepository communityRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.CanonicalBillingHelper canonicalBillingHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.gst.GstRateService gstRateService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.ErpPdfGeneratorService pdfGeneratorService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @GetMapping(value = "/invoices/{id}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadInvoicePdf(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long communityId = caller.getCommunity() != null ? caller.getCommunity().getId() : null;
        Invoice invoice = invoiceRepository.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + id));
        if (!com.manacommunity.api.rbac.service.ErpTenantGuard.isCommunityStaff(principal)
                && (invoice.getResident() == null || !caller.getId().equals(invoice.getResident().getId()))) {
            throw new org.springframework.security.access.AccessDeniedException("Access denied to invoice PDF.");
        }
        var generator = pdfGeneratorService != null
                ? pdfGeneratorService : new com.manacommunity.api.finance.service.ErpPdfGeneratorService();
        byte[] pdf = generator.generateMaintenanceInvoicePdf(invoice);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"invoice-" + invoice.getId() + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    public BillingController(InvoiceRepository invoiceRepository,
                             BillingService billingService,
                             LoggedInUserService loggedInUserService,
                             AppUserRepository appUserRepository,
                             CommunityRepository communityRepository) {
        this.invoiceRepository = invoiceRepository;
        this.billingService = billingService;
        this.loggedInUserService = loggedInUserService;
        this.appUserRepository = appUserRepository;
        this.communityRepository = communityRepository;
    }

    // ── Invoices ──────────────────────────────────────────────────────────

    @GetMapping("/invoices")
    @PreAuthorize("hasAuthority('View Admin')")
    public ResponseEntity<PagedResponse<ResidentInvoiceResponse>> getInvoices(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status) {

        validatePage(page, size);
        size = Math.min(size, MAX_PAGE_SIZE);
        var pageable = PageRequest.of(page, size);
        AppUser user = loggedInUserService.resolve(principal);
        var communityId = user.getCommunity().getId();

        String normalizedStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(java.util.Locale.ROOT);
        if (normalizedStatus != null && !Set.of("UNPAID", "PAID", "OVERDUE", "PARTIAL").contains(normalizedStatus)) {
            throw new IllegalArgumentException("Unsupported invoice status filter.");
        }
        var invoicePage = normalizedStatus != null
                ? invoiceRepository.findByCommunityIdAndStatusOrderByGeneratedAtDesc(communityId, normalizedStatus, pageable)
                : invoiceRepository.findByCommunityIdOrderByGeneratedAtDesc(communityId, pageable);

        return ResponseEntity.ok(PagedResponse.from(invoicePage, this::toInvoiceResponse));
    }

    @GetMapping("/invoices/my")
    public ResponseEntity<Page<ResidentInvoiceResponse>> getMyInvoices(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        validatePage(page, size);
        var invoices = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(
                principal.getId(), PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE)));
        return ResponseEntity.ok(invoices.map(this::toInvoiceResponse));
    }

    @GetMapping("/my-bill")
    public ResponseEntity<ResidentInvoiceResponse> getMyCurrentBill(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String flatNumber) {
        AppUser caller = loggedInUserService.resolve(principal);
        List<Invoice> myInvoices = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(caller.getId());
        return myInvoices.stream()
                .filter(i -> i.getStatus() != null && Set.of("UNPAID", "OVERDUE", "PARTIAL").contains(i.getStatus().toUpperCase(java.util.Locale.ROOT)))
                .filter(i -> communityId == null || (i.getCommunity() != null && communityId.equals(i.getCommunity().getId())))
                .filter(i -> flatNumber == null || flatNumber.isBlank() || (caller.getFlatNo() != null && flatNumber.equalsIgnoreCase(caller.getFlatNo())))
                .findFirst()
                .map(i -> ResponseEntity.ok(toInvoiceResponse(i)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/invoices/{id}/pay")
    @PreAuthorize("hasAuthority('View Admin')")
    public ResponseEntity<ResidentInvoiceResponse> markAsPaid(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        Invoice invoice = billingService.markAsPaid(id, communityId);
        return ResponseEntity.ok(toInvoiceResponse(invoice));
    }

    @GetMapping("/gst-preview")
    public ResponseEntity<BillingService.GstBreakdown> previewGst(@RequestParam BigDecimal amount) {
        return ResponseEntity.ok(billingService.calculateGst(amount));
    }

    @PostMapping("/generate-bulk")
    @PreAuthorize("hasAuthority('View Admin')")
    public ResponseEntity<Map<String, Object>> generateBulk(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody BulkBillingRequest body) {
        AppUser adminUser = loggedInUserService.resolve(principal);
        Long communityId = adminUser.getCommunity().getId();
        Community community = communityRepository.findById(communityId)
                .orElseThrow(() -> new IllegalArgumentException("Community not found"));

        List<AppUser> residents = appUserRepository.findByCommunityIdAndIsActiveTrue(communityId);
        if (residents.isEmpty()) {
            return ResponseEntity.ok(Map.of("generated", 0, "message", "No active residents found"));
        }

        BigDecimal maintenancePerSqft = zero(body.maintenancePerSqft());
        BigDecimal sinkingFund = zero(body.sinkingFund());
        BigDecimal waterCharges = zero(body.waterChargesPerUnit());
        BigDecimal dgCharges = zero(body.dgCharges());
        if (maintenancePerSqft.signum() > 0 && canonicalBillingHelper == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Per-square-foot billing is unavailable until verified flat-area records are connected.");
        }
        if (maintenancePerSqft.signum() == 0 && sinkingFund.signum() == 0
                && waterCharges.signum() == 0 && dgCharges.signum() == 0) {
            throw new IllegalArgumentException("At least one positive billing charge is required.");
        }
        boolean applyGst = body.applyGst() == null || body.applyGst();
        int dueInDays = body.dueInDays() != null ? body.dueInDays() : 15;
        String billingMonth = body.billingMonth() != null ? body.billingMonth() : "";

        String datePrefix = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        LocalDate dueDate = LocalDate.now().plusDays(dueInDays);
        long baseSeq = invoiceRepository.countByCommunityId(communityId);

        int generated = 0;
        for (AppUser resident : residents) {
            BigDecimal sqft = canonicalBillingHelper != null
                    ? canonicalBillingHelper.resolveResidentFlatSqft(resident, communityId)
                    : new BigDecimal("1000.00");
            BigDecimal areaCharge = maintenancePerSqft.multiply(sqft).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal gstSubjectCharges = areaCharge.add(sinkingFund).add(dgCharges);
            BigDecimal taxable = gstSubjectCharges.add(waterCharges);
            BigDecimal cgst = BigDecimal.ZERO;
            BigDecimal sgst = BigDecimal.ZERO;
            if (applyGst) {
                if (canonicalBillingHelper != null) {
                    if (canonicalBillingHelper.isCommunityGstRegistered(community)) {
                        com.manacommunity.api.finance.gst.LineGst.Rates rates = gstRateService != null
                                ? gstRateService.ratesOn(communityId, LocalDate.now())
                                : com.manacommunity.api.finance.gst.LineGst.Rates.standard();
                        var gst = com.manacommunity.api.finance.gst.LineGst.compute(java.util.Map.of(
                                com.manacommunity.api.finance.gst.LineGst.Charge.MAINTENANCE, areaCharge,
                                com.manacommunity.api.finance.gst.LineGst.Charge.SINKING_FUND, sinkingFund,
                                com.manacommunity.api.finance.gst.LineGst.Charge.OTHER, dgCharges,
                                com.manacommunity.api.finance.gst.LineGst.Charge.WATER, waterCharges), rates);
                        cgst = gst.cgst();
                        sgst = gst.sgst();
                    }
                } else {
                    BillingService.GstBreakdown gst = billingService.calculateGst(gstSubjectCharges);
                    cgst = gst.cgst();
                    sgst = gst.sgst();
                }
            }
            BigDecimal total = taxable.add(cgst).add(sgst);
            String invoiceNumber = String.format("INV-%s-%04d", datePrefix, baseSeq + generated + 1);
            String notes = "{\"billingMonth\":\"" + billingMonth + "\",\"maintenancePerSqft\":"
                    + maintenancePerSqft + ",\"sinkingFund\":" + sinkingFund
                    + ",\"waterCharges\":" + waterCharges + ",\"dgCharges\":" + dgCharges + "}";

            Invoice invoice = Invoice.builder()
                    .invoiceNumber(invoiceNumber)
                    .resident(resident)
                    .community(community)
                    .taxableAmount(taxable)
                    .cgst(cgst)
                    .sgst(sgst)
                    .totalAmount(total)
                    .dueDate(dueDate)
                    .status("UNPAID")
                    .build();
            Invoice saved = invoiceRepository.save(invoice);
            if (eventPublisher != null && saved != null && saved.getId() != null
                    && community != null && community.getId() != null
                    && total.signum() > 0) {
                eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                        com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                                .communityId(community.getId())
                                .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.BILLING)
                                .sourceDocumentType("MAINTENANCE_INVOICE_ISSUED")
                                .sourceDocumentId(saved.getId())
                                .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.RECEIVABLE_INVOICE_ISSUED)
                                .baseAmount(taxable)
                                .taxAmount(cgst.add(sgst))
                                .entryDate(LocalDate.now())
                                .narration("Maintenance invoice issued: " + invoiceNumber)
                                .build()));
            }
            generated++;
        }

        return ResponseEntity.ok(Map.of("generated", generated, "billingMonth", billingMonth));
    }

    // ── Mappers ───────────────────────────────────────────────────────────

    private ResidentInvoiceResponse toInvoiceResponse(Invoice i) {
        return ResidentInvoiceResponse.builder()
                .id(i.getId())
                .invoiceNumber(i.getInvoiceNumber())
                .residentName(i.getResident() != null ? i.getResident().getFullName() : null)
                .residentId(i.getResident() != null ? i.getResident().getId() : null)
                .flatNo(i.getResident() != null ? i.getResident().getFlatNo() : null)
                .taxableAmount(i.getTaxableAmount())
                .cgst(i.getCgst())
                .sgst(i.getSgst())
                .totalAmount(i.getTotalAmount())
                .dueDate(i.getDueDate() != null ? i.getDueDate().toString() : null)
                .status(i.getStatus())
                .pdfUrl(i.getPdfUrl())
                .eventTitle(i.getExpense() != null ? i.getExpense().getTitle() : null)
                .generatedAt(i.getGeneratedAt())
                .paidAt(i.getPaidAt())
                .build();
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1) {
            throw new IllegalArgumentException("page must be non-negative and size must be positive.");
        }
    }

    private static BigDecimal zero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
