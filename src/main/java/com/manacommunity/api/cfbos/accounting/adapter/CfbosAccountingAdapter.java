package com.manacommunity.api.cfbos.accounting.adapter;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.expense.entity.CfbosExpense;
import com.manacommunity.api.cfbos.payment.entity.CfbosPayment;
import com.manacommunity.api.cfbos.payment.entity.CfbosRefund;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Translates business events from other CFBOS modules into double-entry
 * journal entries via AccountingEngine.  All methods require an active
 * transaction (MANDATORY) so they participate in the caller's unit of work.
 *
 * Account codes referenced below must exist in the chart of accounts;
 * the community's AccountingEngine falls back to global codes when
 * community-scoped codes are not found.
 */
/**
 * @deprecated Replaced by {@link com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService}
 * and {@link com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent}.
 * Kept only for backward compatibility until callers are fully retired.
 */
@Deprecated(forRemoval = false)
@Slf4j
@Service
@RequiredArgsConstructor
public class CfbosAccountingAdapter {

    // Standard chart-of-accounts codes used across communities.
    private static final String ACC_RECEIVABLE      = "1200"; // Accounts Receivable
    private static final String ACC_REVENUE         = "4000"; // Service Revenue
    private static final String ACC_PAYABLE         = "2100"; // Accounts Payable
    private static final String ACC_EXPENSE         = "6000"; // Operating Expenses
    private static final String ACC_CASH            = "1100"; // Cash / Bank
    private static final String ACC_WALLET_LIABILITY = "2500"; // Wallet Advance Liability

    private final AccountingEngine accountingEngine;

    /** DR: Accounts Receivable | CR: Revenue  — when an invoice is raised. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onInvoiceRaised(CfbosInvoice invoice) {
        JournalEntryRequest req = JournalEntryRequest.builder()
                .communityId(invoice.getCommunityId())
                .entryDate(invoice.getInvoiceDate())
                .narration("Invoice raised: " + invoice.getInvoiceNumber())
                .sourceModule(SourceModule.BILLING)
                .sourceDocumentType("CfbosInvoice")
                .sourceDocumentId(invoice.getId())
                .lines(List.of(
                        debit(ACC_RECEIVABLE, invoice.getTotalAmount()),
                        credit(ACC_REVENUE,   invoice.getTotalAmount())
                ))
                .build();
        post(req);
    }

    /** DR: Cash | CR: Accounts Receivable  — when a payment is recorded. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onPaymentReceived(CfbosPayment payment) {
        JournalEntryRequest req = JournalEntryRequest.builder()
                .entryDate(payment.getPaymentDate())
                .narration("Payment received: " + payment.getPaymentNumber())
                .sourceModule(SourceModule.PAYMENT)
                .sourceDocumentType("CfbosPayment")
                .sourceDocumentId(payment.getId())
                .lines(List.of(
                        debit(ACC_CASH,       payment.getAmount()),
                        credit(ACC_RECEIVABLE, payment.getAmount())
                ))
                .build();
        post(req);
    }

    /**
     * When a resident pre-pays (advance/wallet top-up):
     * DR: Cash | CR: Wallet Advance Liability
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onAdvanceReceived(CfbosPayment payment) {
        JournalEntryRequest req = JournalEntryRequest.builder()
                .entryDate(payment.getPaymentDate())
                .narration("Advance received: " + payment.getPaymentNumber())
                .sourceModule(SourceModule.PAYMENT)
                .sourceDocumentType("CfbosPaymentAdvance")
                .sourceDocumentId(payment.getId())
                .lines(List.of(
                        debit(ACC_CASH,            payment.getAmount()),
                        credit(ACC_WALLET_LIABILITY, payment.getAmount())
                ))
                .build();
        post(req);
    }

    /** DR: Expense | CR: Accounts Payable  — when an expense claim is approved. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onExpenseApproved(CfbosExpense expense) {
        JournalEntryRequest req = JournalEntryRequest.builder()
                .communityId(expense.getCommunityId())
                .entryDate(expense.getExpenseDate())
                .narration("Expense approved: " + expense.getExpenseNumber())
                .sourceModule(SourceModule.EXPENSE)
                .sourceDocumentType("CfbosExpense")
                .sourceDocumentId(expense.getId())
                .lines(List.of(
                        debit(ACC_EXPENSE,  expense.getTotalAmount()),
                        credit(ACC_PAYABLE, expense.getTotalAmount())
                ))
                .build();
        post(req);
    }

    /**
     * DR: Accounts Receivable (reduces) | CR: Cash (reduces) — net effect is
     * reversed via AccountingEngine.reverseJournalEntry on the original payment
     * journal entry.  Alternatively, post a direct reversal entry.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onRefundIssued(CfbosRefund refund, LocalDate refundDate) {
        JournalEntryRequest req = JournalEntryRequest.builder()
                .entryDate(refundDate)
                .narration("Refund issued: " + refund.getId())
                .sourceModule(SourceModule.PAYMENT)
                .sourceDocumentType("CfbosRefund")
                .sourceDocumentId(refund.getId())
                .lines(List.of(
                        debit(ACC_RECEIVABLE, refund.getAmount()),
                        credit(ACC_CASH,      refund.getAmount())
                ))
                .build();
        post(req);
    }

    // ---- helpers ----

    private void post(JournalEntryRequest req) {
        try {
            accountingEngine.createAndPostJournalEntry(req);
        } catch (Exception ex) {
            log.error("AccountingAdapter failed to post journal entry for {} {}: {}",
                    req.getSourceDocumentType(), req.getSourceDocumentId(), ex.getMessage(), ex);
            throw ex;
        }
    }

    private static JournalEntryRequest.LineRequest debit(String accountCode, BigDecimal amount) {
        return JournalEntryRequest.LineRequest.builder()
                .accountCode(accountCode)
                .debitAmount(amount)
                .creditAmount(BigDecimal.ZERO)
                .build();
    }

    private static JournalEntryRequest.LineRequest credit(String accountCode, BigDecimal amount) {
        return JournalEntryRequest.LineRequest.builder()
                .accountCode(accountCode)
                .debitAmount(BigDecimal.ZERO)
                .creditAmount(amount)
                .build();
    }
}
