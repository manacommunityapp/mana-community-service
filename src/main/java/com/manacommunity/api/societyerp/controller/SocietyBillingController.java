package com.manacommunity.api.societyerp.controller;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.societyerp.model.FlatBillingProfile;
import com.manacommunity.api.societyerp.model.MaintenanceBillingConfig;
import com.manacommunity.api.societyerp.model.PaymentReceipt;
import com.manacommunity.api.societyerp.model.SocietyInvoice;
import com.manacommunity.api.societyerp.service.SocietyBillingEngine;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/*
 * Disabled by default: invoices and receipts live only in memory and are lost on restart.
 * Resident billing runs through IdempotentBillingService (/api/society-erp/billing/run).
 */
/**
 * Legacy Society ERP Billing & Payments REST Controller (in-memory prototype).
 * @deprecated Superseded by {@link com.manacommunity.api.finance.controller.MaintenanceDuesController},
 * {@link com.manacommunity.api.controller.BillingController}, and {@link com.manacommunity.api.cfbos.invoice.engine.InvoiceEngine}.
 */
@Deprecated(forRemoval = false)
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "app.legacy.in-memory-society-billing", havingValue = "true")
@RestController
@RequestMapping("/api/v1/society-erp")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SocietyBillingController {

    private final SocietyBillingEngine billingEngine;

    @Getter
    @Setter
    public static class GenerateInvoiceRequest {
        private MaintenanceBillingConfig config;
        private FlatBillingProfile flat;
        private LocalDate invoiceDate;
    }

    @Getter
    @Setter
    public static class PaymentCallbackRequest {
        private String invoiceId;
        private String paymentId;
        private String utr;
        private String paymentMethod;
        private BigDecimal amountPaid;
        private MaintenanceBillingConfig config;
    }

    @PostMapping("/invoices/generate")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT','ESTATE_MANAGER')")
    public ResponseEntity<SocietyInvoice> generateInvoice(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GenerateInvoiceRequest req) {
        Long scopedCid = resolveStringSocietyId(principal, req.getConfig() != null ? req.getConfig().getSocietyId() : null);
        if (req.getConfig() != null && !ErpTenantGuard.isSuperAdmin(principal)) {
            req.getConfig().setSocietyId(String.valueOf(scopedCid));
        }
        LocalDate invDate = req.getInvoiceDate() != null ? req.getInvoiceDate() : LocalDate.now();
        SocietyInvoice invoice = billingEngine.generateInvoice(req.getConfig(), req.getFlat(), invDate);
        return ResponseEntity.status(HttpStatus.CREATED).body(invoice);
    }

    @GetMapping("/invoices/{invoiceId}")
    public ResponseEntity<SocietyInvoice> getInvoice(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String invoiceId) {
        SocietyInvoice invoice = billingEngine.getInvoice(invoiceId);
        if (invoice == null) {
            return ResponseEntity.notFound().build();
        }
        verifySocietyAccess(principal, invoice.getSocietyId());
        return ResponseEntity.ok(invoice);
    }

    @PostMapping("/payments/callback")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT')")
    public ResponseEntity<PaymentReceipt> processPaymentCallback(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody PaymentCallbackRequest req) {
        SocietyInvoice invoice = billingEngine.getInvoice(req.getInvoiceId());
        if (invoice != null) {
            verifySocietyAccess(principal, invoice.getSocietyId());
        } else if (req.getConfig() != null) {
            resolveStringSocietyId(principal, req.getConfig().getSocietyId());
        } else {
            ErpTenantGuard.requireCommunityId(principal);
        }
        PaymentReceipt receipt = billingEngine.processPaymentCallback(
                req.getInvoiceId(),
                req.getPaymentId(),
                req.getUtr(),
                req.getPaymentMethod(),
                req.getAmountPaid(),
                req.getConfig()
        );
        return ResponseEntity.ok(receipt);
    }

    @GetMapping(value = "/receipts/{receiptNumber}/pdf", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> downloadReceiptPdf(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String receiptNumber) {
        PaymentReceipt receipt = billingEngine.getReceipt(receiptNumber);
        if (receipt == null) {
            return ResponseEntity.notFound().build();
        }
        verifySocietyAccess(principal, receipt.getSocietyId());
        String pdfContent = billingEngine.generateReceiptPdfContent(receiptNumber);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + receiptNumber + ".txt\"")
                .body(pdfContent);
    }

    private Long resolveStringSocietyId(UserPrincipal principal, String societyId) {
        Long requested = null;
        if (societyId != null && !societyId.isBlank()) {
            try {
                requested = Long.parseLong(societyId.trim());
            } catch (NumberFormatException ignored) {
                if (!ErpTenantGuard.isSuperAdmin(principal)) {
                    throw new org.springframework.security.access.AccessDeniedException(
                            "Non-numeric societyId cannot be validated across tenants.");
                }
                return null;
            }
        }
        return ErpTenantGuard.resolveScopedCommunityId(principal, requested);
    }

    private void verifySocietyAccess(UserPrincipal principal, String entitySocietyId) {
        Long parsed = null;
        if (entitySocietyId != null && !entitySocietyId.isBlank()) {
            try {
                parsed = Long.parseLong(entitySocietyId.trim());
            } catch (NumberFormatException ignored) {
                parsed = null;
            }
        }
        ErpTenantGuard.requireSameCommunity(principal, parsed);
    }
}
