package com.manacommunity.api.cfbos.invoice.controller;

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

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository cfbosInvoiceRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.ErpPdfGeneratorService pdfGeneratorService;

    @GetMapping(value = "/{id}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadPdf(@PathVariable Long id) {
        var inv = cfbosInvoiceRepository != null
                ? cfbosInvoiceRepository.findById(id)
                        .orElseThrow(() -> new IllegalArgumentException("CFBOS invoice not found: " + id))
                : null;
        if (inv == null) {
            return ResponseEntity.notFound().build();
        }
        var generator = pdfGeneratorService != null
                ? pdfGeneratorService : new com.manacommunity.api.finance.service.ErpPdfGeneratorService();
        byte[] pdf = generator.generateCfbosInvoicePdf(inv);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"cfbos-invoice-" + inv.getId() + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @PostMapping("/generate/run/{billingRunId}")
    public ResponseEntity<List<InvoiceResponse>> generateFromRun(@PathVariable Long billingRunId) {
        return ResponseEntity.ok(invoiceService.generateInvoicesFromRun(billingRunId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<InvoiceResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.getInvoiceById(id));
    }

    @GetMapping("/resident/{residentId}")
    public ResponseEntity<List<InvoiceResponse>> getByResident(@PathVariable Long residentId) {
        return ResponseEntity.ok(invoiceService.getInvoicesByResident(residentId));
    }

    @GetMapping
    public ResponseEntity<List<InvoiceResponse>> getAll() {
        return ResponseEntity.ok(invoiceService.getAllInvoices());
    }
}
