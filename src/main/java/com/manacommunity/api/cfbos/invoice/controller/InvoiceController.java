package com.manacommunity.api.cfbos.invoice.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.cfbos.invoice.dto.InvoiceResponse;
import com.manacommunity.api.cfbos.invoice.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController("cfbosInvoiceController")
@RequestMapping("/api/cfbos/invoices")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('Manage Finance') or hasAuthority('Admin') or hasAuthority('Finance Admin')")
public class InvoiceController {

    private final InvoiceService invoiceService;
    private final LoggedInUserService loggedInUserService;
    private final AppUserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository cfbosInvoiceRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.ErpPdfGeneratorService pdfGeneratorService;

    @GetMapping(value = "/{id}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadPdf(@PathVariable Long id,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        var inv = cfbosInvoiceRepository != null
                ? cfbosInvoiceRepository.findById(id)
                        .orElseThrow(() -> new IllegalArgumentException("CFBOS invoice not found: " + id))
                : null;
        if (inv == null) {
            return ResponseEntity.notFound().build();
        }
        AccessRules.requireSociety(loggedInUserService.resolve(principal), inv.getCommunityId(), "Invoice");
        var generator = pdfGeneratorService != null
                ? pdfGeneratorService : new com.manacommunity.api.finance.service.ErpPdfGeneratorService();
        byte[] pdf = generator.generateCfbosInvoicePdf(inv);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"cfbos-invoice-" + inv.getId() + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    /** Billing runs do not record a society, so only a platform administrator can work with them. */
    @PostMapping("/generate/run/{billingRunId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<InvoiceResponse>> generateFromRun(@PathVariable Long billingRunId) {
        return ResponseEntity.ok(invoiceService.generateInvoicesFromRun(billingRunId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<InvoiceResponse> getById(@PathVariable Long id,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        var caller = loggedInUserService.resolve(principal);
        if (!AccessRules.isPlatformAdmin(caller)) {
            var invoice = cfbosInvoiceRepository == null ? null : cfbosInvoiceRepository.findById(id).orElse(null);
            AccessRules.requireSociety(caller, invoice == null ? null : invoice.getCommunityId(), "Invoice");
        }
        return ResponseEntity.ok(invoiceService.getInvoiceById(id));
    }

    @GetMapping("/resident/{residentId}")
    public ResponseEntity<List<InvoiceResponse>> getByResident(@PathVariable Long residentId,
                                                               @AuthenticationPrincipal UserPrincipal principal) {
        AccessRules.requireMayManage(loggedInUserService.resolve(principal),
                userRepository.findById(residentId).orElse(null));
        return ResponseEntity.ok(invoiceService.getInvoicesByResident(residentId));
    }

    @GetMapping
    public ResponseEntity<List<InvoiceResponse>> getAll(@AuthenticationPrincipal UserPrincipal principal) {
        var caller = loggedInUserService.resolve(principal);
        if (AccessRules.isPlatformAdmin(caller)) {
            return ResponseEntity.ok(invoiceService.getAllInvoices());
        }
        if (cfbosInvoiceRepository == null || caller.getCommunity() == null) {
            return ResponseEntity.ok(List.of());
        }
        var own = cfbosInvoiceRepository.findByCommunityId(caller.getCommunity().getId()).stream()
                .map(invoice -> invoice.getId())
                .collect(java.util.stream.Collectors.toSet());
        return ResponseEntity.ok(invoiceService.getAllInvoices().stream()
                .filter(invoice -> own.contains(invoice.getId()))
                .toList());
    }
}
