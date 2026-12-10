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
        KITTY_PAYOUT_RECORDED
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
}
