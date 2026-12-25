package com.manacommunity.api.cfbos.accounting.dto;

import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Canonical posting command emitted by any business module so all financial
 * activity lands in {@link com.manacommunity.api.cfbos.accounting.engine.AccountingEngine}
 * with a consistent {@link SourceModule}, document idempotency key, and balanced entries.
 */
@Value
@Builder
@Jacksonized
public class FinancialPostingCommand {

    public enum PostingType {
        /** DR Accounts Receivable / CR Module Revenue (+ Output Tax) */
        RECEIVABLE_INVOICE_ISSUED,
        /** DR Bank/Cash / CR Module Revenue or Accounts Receivable (+ Fee Income) */
        PAYMENT_CAPTURED,
        /** DR Module Expense (+ Input Tax) / CR Accounts Payable */
        PAYABLE_INVOICE_ISSUED,
        /** DR Accounts Payable / CR Bank/Cash */
        PAYABLE_INVOICE_PAID,
        /** DR Module Expense (+ Input Tax) / CR Accounts Payable */
        EXPENSE_INCURRED,
        /** DR Accounts Payable / CR Bank/Cash */
        EXPENSE_PAID,
        /** DR Accounts Receivable (or Module Revenue) / CR Bank/Cash — bounced payment or refund */
        PAYMENT_REVERSED,
        /** DR Module Revenue / CR Accounts Receivable — credit note adjustment */
        RECEIVABLE_CREDIT_NOTE,
        /** DR Cash in Hand (1001) / CR COD Collections with Riders (1020) — rider cash hand-in */
        COD_REMITTED_TO_OFFICE,
        /** DR Bank Account (1110) / CR Cash in Hand (1001) — cash deposit to bank */
        CASH_DEPOSITED_TO_BANK,
        /** DR Partner Commission Receivable (1210) / CR Fee Income (4002) — partner cash trips/orders */
        PARTNER_COMMISSION_ACCRUED,
        /** DR Clearing/Expense / CR AP (netPayable) + CR Fee Income (commission) + CR Output GST + CR TDS Payable */
        VENDOR_SETTLEMENT_ACCRUED,
        /** DR Social Circle Pool Clearing (1220) / CR Social Circle Member Pool Obligation (2520) */
        KITTY_CONTRIBUTION_RECORDED,
        /** DR Social Circle Member Pool Obligation (2520) / CR Social Circle Pool Clearing (1220) */
        KITTY_PAYOUT_RECORDED,
        /**
         * Approved payroll run, from {@link #payroll}: DR Salaries and Wages (5100) for gross + employer PF/ESI;
         * CR Salaries Payable (2200) net of reimbursements, PF Payable (2140), ESI Payable (2150),
         * Professional Tax Payable (2160) and TDS Payable (2130).
         */
        PAYROLL_ACCRUED,
        /** Salaries paid: DR Salaries Payable (2200) + DR Accounts Payable (reimbursements) / CR Bank. */
        PAYROLL_PAID
    }

    /** Which asset settlement leg receives or pays the funds. Defaults to {@link #BANK}. */
    public enum PaymentChannel {
        BANK,
        CASH,
        COD_RIDER,
        PARTNER_RECEIVABLE
    }

    Long communityId;
    SourceModule sourceModule;
    String sourceDocumentType;
    Long sourceDocumentId;
    PostingType postingType;
    @Builder.Default
    PaymentChannel paymentChannel = PaymentChannel.BANK;
    BigDecimal baseAmount;
    @Builder.Default
    BigDecimal taxAmount = BigDecimal.ZERO;
    @Builder.Default
    BigDecimal feeAmount = BigDecimal.ZERO;
    @Builder.Default
    BigDecimal withholdingTaxAmount = BigDecimal.ZERO;
    LocalDate entryDate;
    String narration;
    Long costCenterId;
    Long fundId;
    /**
     * For {@link PostingType#PAYMENT_CAPTURED}: when true, credits Accounts Receivable
     * (clearing an accrued receivable); when false, credits the module's Revenue account directly.
     */
    @Builder.Default
    boolean clearReceivable = false;

    /** Amounts for {@link PostingType#PAYROLL_ACCRUED} and {@link PostingType#PAYROLL_PAID}. */
    PayrollAmounts payroll;

    /**
     * One payroll run's totals. {@code reimbursements} are expense claims paid with salary; they were
     * expensed when approved, so they are paid from Accounts Payable, not accrued again as salary.
     */
    public record PayrollAmounts(BigDecimal gross, BigDecimal employerPf, BigDecimal employerEsi,
                                 BigDecimal pf, BigDecimal esi, BigDecimal professionalTax, BigDecimal tds,
                                 BigDecimal netPay, BigDecimal reimbursements) {
        /** Net salary owed to employees, excluding reimbursements. */
        public BigDecimal salaryPayable() {
            return nz(netPay).subtract(nz(reimbursements));
        }

        public BigDecimal salaryCost() {
            return nz(gross).add(nz(employerPf)).add(nz(employerEsi));
        }

        public static BigDecimal nz(BigDecimal v) {
            return v == null ? BigDecimal.ZERO : v;
        }
    }

    /** PAYMENT_CAPTURED: credit the wallet advance liability (a resident topping up their wallet), not income. */
    @Builder.Default
    boolean creditWalletLiability = false;
}
