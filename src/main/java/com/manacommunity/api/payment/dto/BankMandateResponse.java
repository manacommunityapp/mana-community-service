package com.manacommunity.api.payment.dto;

import com.manacommunity.api.payment.entity.BankMandate;

import java.time.LocalDateTime;

/** Resident-safe view of a bank mandate. Never includes the full account number. */
public record BankMandateResponse(
        Long id,
        String bankName,
        String accountLast4,
        String ifsc,
        String mandateRef,
        String status,
        LocalDateTime registeredAt,
        LocalDateTime createdAt,
        LocalDateTime nextDebitDate,
        java.math.BigDecimal monthlyAmount) {

    public static BankMandateResponse from(BankMandate mandate) {
        if (mandate == null) return null;
        String accountNumber = mandate.getAccountNumber();
        String last4 = accountNumber == null || accountNumber.length() < 4
                ? null
                : accountNumber.substring(accountNumber.length() - 4);
        LocalDateTime createdAt = mandate.getCreatedAt();
        return new BankMandateResponse(
                mandate.getId(), mandate.getBankName(), last4, mandate.getIfsc(),
                mandate.getMandateRef(), mandate.getStatus(), createdAt, createdAt,
                null, mandate.getMonthlyAmount());
    }
}
