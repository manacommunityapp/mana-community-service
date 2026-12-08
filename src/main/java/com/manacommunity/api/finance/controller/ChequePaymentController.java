package com.manacommunity.api.finance.controller;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.invoice.enums.InvoiceStatus;
import com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.finance.entity.ChequePaymentRecord;
import com.manacommunity.api.finance.ledger.GeneralLedgerEntryService;
import com.manacommunity.api.finance.repository.ChequePaymentRecordRepository;
import com.manacommunity.api.finance.service.AccountingFreezeChecker;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.service.LedgerService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/finance/cheques")
@RequiredArgsConstructor
public class ChequePaymentController {

    private static final BigDecimal DEFAULT_BOUNCE_FEE = new BigDecimal("250.00");

    private final ChequePaymentRecordRepository chequeRepo;

    @Autowired(required = false)
    private InvoiceRepository invoiceRepository;

    @Autowired(required = false)
    private CfbosInvoiceRepository cfbosInvoiceRepository;

    @Autowired(required = false)
    private GeneralLedgerEntryService generalLedgerEntryService;

    @Autowired(required = false)
    private AccountingFreezeChecker accountingFreezeChecker;

    @Autowired(required = false)
    private LedgerService ledgerService;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @GetMapping
    @PreAuthorize("hasAuthority('View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT')")
    public ResponseEntity<List<ChequePaymentRecord>> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        List<ChequePaymentRecord> result = status != null && !status.isBlank()
                ? chequeRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, status)
                : chequeRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return ResponseEntity.ok(result);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT')")
    @Transactional
    public ResponseEntity<ChequePaymentRecord> record(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        LocalDate chequeDate = body.get("chequeDate") != null
                ? LocalDate.parse(body.get("chequeDate").toString()) : LocalDate.now();
        if (accountingFreezeChecker != null) {
            accountingFreezeChecker.assertNotFrozen(communityId, chequeDate);
        }
        ChequePaymentRecord cheque = ChequePaymentRecord.builder()
                .communityId(communityId)
                .residentUserId(body.get("residentUserId") != null
                        ? Long.parseLong(body.get("residentUserId").toString()) : null)
                .flatNo((String) body.get("flatNo"))
                .amount(new BigDecimal(body.get("amount").toString()))
                .chequeNumber((String) body.get("chequeNumber"))
                .bankName((String) body.get("bankName"))
                .chequeDate(chequeDate)
                .invoiceId(body.get("invoiceId") != null
                        ? Long.parseLong(body.get("invoiceId").toString()) : null)
                .remarks((String) body.get("remarks"))
                .status("IN_HAND")
                .build();
        return ResponseEntity.ok(chequeRepo.save(cheque));
    }

    @PutMapping("/{id}/deposit")
    @PreAuthorize("hasAuthority('View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT')")
    @Transactional
    public ResponseEntity<ChequePaymentRecord> deposit(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        ChequePaymentRecord cheque = chequeRepo.findById(id)
                .filter(c -> c.getCommunityId().equals(communityId))
                .orElseThrow(() -> new IllegalArgumentException("Cheque not found: " + id));
        if (accountingFreezeChecker != null) {
            accountingFreezeChecker.assertNotFrozen(communityId, LocalDate.now());
        }
        cheque.setStatus("DEPOSITED");
        cheque.setDepositedDate(LocalDate.now());
        return ResponseEntity.ok(chequeRepo.save(cheque));
    }

    @PutMapping("/{id}/clear")
    @PreAuthorize("hasAuthority('View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT')")
    @Transactional
    public ResponseEntity<ChequePaymentRecord> clear(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        ChequePaymentRecord cheque = chequeRepo.findById(id)
                .filter(c -> c.getCommunityId().equals(communityId))
                .orElseThrow(() -> new IllegalArgumentException("Cheque not found: " + id));
        LocalDate clearDate = LocalDate.now();
        if (accountingFreezeChecker != null) {
            accountingFreezeChecker.assertNotFrozen(communityId, clearDate);
        }
        cheque.setStatus("CLEARED");
        cheque.setClearedDate(clearDate);
        if (body != null && body.get("invoiceId") != null) {
            cheque.setInvoiceId(Long.parseLong(body.get("invoiceId").toString()));
        }
        ChequePaymentRecord saved = chequeRepo.save(cheque);

        if (saved.getInvoiceId() != null && invoiceRepository != null) {
            invoiceRepository.findByIdAndCommunityId(saved.getInvoiceId(), communityId).ifPresent(inv -> {
                if (!"PAID".equalsIgnoreCase(inv.getStatus())) {
                    inv.setStatus("PAID");
                    inv.setPaidAt(LocalDateTime.now());
                    invoiceRepository.save(inv);
                }
                if (ledgerService != null) {
                    ledgerService.recordPaymentEntry(communityId, inv, "CHEQUE");
                }
            });
        }
        if (body != null && body.get("cfbosInvoiceId") != null && cfbosInvoiceRepository != null) {
            Long cfbosId = Long.parseLong(body.get("cfbosInvoiceId").toString());
            cfbosInvoiceRepository.findById(cfbosId)
                    .filter(inv -> inv.getCommunityId() == null || communityId.equals(inv.getCommunityId()))
                    .ifPresent(inv -> {
                        inv.setAmountPaid(inv.getTotalAmount());
                        inv.setBalanceDue(BigDecimal.ZERO);
                        inv.setStatus(InvoiceStatus.PAID);
                        cfbosInvoiceRepository.save(inv);
                    });
        }
        if (generalLedgerEntryService != null && saved.getAmount() != null && saved.getAmount().compareTo(BigDecimal.ZERO) > 0) {
            generalLedgerEntryService.postDoubleEntry(
                    communityId,
                    "1010", "1100",
                    saved.getAmount(),
                    "Cheque cleared #" + saved.getChequeNumber() + " (" + saved.getBankName() + ")",
                    "CHEQUE_CLEAR",
                    "CHQ-" + saved.getId(),
                    clearDate);
        }
        if (eventPublisher != null && saved.getAmount() != null && saved.getAmount().compareTo(BigDecimal.ZERO) > 0) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(communityId)
                    .sourceModule(SourceModule.MAINTENANCE)
                    .sourceDocumentType("CHEQUE_CLEAR")
                    .sourceDocumentId(saved.getId())
                    .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                    .baseAmount(saved.getAmount())
                    .entryDate(clearDate)
                    .narration("Cheque cleared #" + saved.getChequeNumber() + " (" + saved.getBankName() + ")")
                    .clearReceivable(true)
                    .build()));
        }
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/{id}/bounce")
    @PreAuthorize("hasAuthority('View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT')")
    @Transactional
    public ResponseEntity<ChequePaymentRecord> bounce(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        ChequePaymentRecord cheque = chequeRepo.findById(id)
                .filter(c -> c.getCommunityId().equals(communityId))
                .orElseThrow(() -> new IllegalArgumentException("Cheque not found: " + id));
        LocalDate bounceDate = LocalDate.now();
        if (accountingFreezeChecker != null) {
            accountingFreezeChecker.assertNotFrozen(communityId, bounceDate);
        }
        boolean wasCleared = "CLEARED".equalsIgnoreCase(cheque.getStatus());
        cheque.setStatus("BOUNCED");
        if (body != null && body.get("remarks") != null) {
            cheque.setRemarks(body.get("remarks").toString());
        }
        ChequePaymentRecord saved = chequeRepo.save(cheque);

        BigDecimal bounceFee = DEFAULT_BOUNCE_FEE;
        if (body != null && body.get("bounceFee") != null) {
            bounceFee = new BigDecimal(body.get("bounceFee").toString());
        }

        if (saved.getInvoiceId() != null && invoiceRepository != null) {
            Invoice inv = invoiceRepository.findByIdAndCommunityId(saved.getInvoiceId(), communityId).orElse(null);
            if (inv != null) {
                inv.setStatus("OVERDUE");
                inv.setPaidAt(null);
                if (bounceFee.compareTo(BigDecimal.ZERO) > 0) {
                    inv.setTotalAmount((inv.getTotalAmount() != null ? inv.getTotalAmount() : BigDecimal.ZERO).add(bounceFee));
                }
                invoiceRepository.save(inv);
            }
        }
        if (generalLedgerEntryService != null) {
            if (wasCleared && saved.getAmount() != null && saved.getAmount().compareTo(BigDecimal.ZERO) > 0) {
                generalLedgerEntryService.postDoubleEntry(
                        communityId,
                        "1100", "1010",
                        saved.getAmount(),
                        "Reversal on bounced cheque #" + saved.getChequeNumber(),
                        "CHEQUE_BOUNCE",
                        "CHQ-" + saved.getId(),
                        bounceDate);
            }
            if (bounceFee.compareTo(BigDecimal.ZERO) > 0) {
                generalLedgerEntryService.postDoubleEntry(
                        communityId,
                        "1100", "3100",
                        bounceFee,
                        "Cheque bounce fee #" + saved.getChequeNumber(),
                        "CHEQUE_BOUNCE_FEE",
                        "CHQ-" + saved.getId(),
                        bounceDate);
            }
        }
        if (eventPublisher != null) {
            if (wasCleared && saved.getAmount() != null && saved.getAmount().compareTo(BigDecimal.ZERO) > 0) {
                eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                        .communityId(communityId)
                        .sourceModule(SourceModule.MAINTENANCE)
                        .sourceDocumentType("CHEQUE_BOUNCE")
                        .sourceDocumentId(saved.getId())
                        .postingType(FinancialPostingCommand.PostingType.PAYMENT_REVERSED)
                        .baseAmount(saved.getAmount())
                        .entryDate(bounceDate)
                        .narration("Reversal on bounced cheque #" + saved.getChequeNumber())
                        .clearReceivable(true)
                        .build()));
            }
            if (bounceFee.compareTo(BigDecimal.ZERO) > 0) {
                eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                        .communityId(communityId)
                        .sourceModule(SourceModule.MAINTENANCE)
                        .sourceDocumentType("CHEQUE_BOUNCE_FEE")
                        .sourceDocumentId(saved.getId())
                        .postingType(FinancialPostingCommand.PostingType.RECEIVABLE_INVOICE_ISSUED)
                        .baseAmount(bounceFee)
                        .entryDate(bounceDate)
                        .narration("Cheque bounce fee #" + saved.getChequeNumber())
                        .build()));
            }
        }
        return ResponseEntity.ok(saved);
    }
}
