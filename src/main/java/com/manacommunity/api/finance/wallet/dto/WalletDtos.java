package com.manacommunity.api.finance.wallet.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;

public class WalletDtos {

    public record WalletResponse(
        Long id, Long residentId, Long communityId,
        BigDecimal balance, BigDecimal creditLimit,
        String currency, String status, String upiVirtualId
    ) {}

    public record WalletTransactionResponse(
        Long id, String txnType, String direction,
        BigDecimal amount, BigDecimal balanceAfter,
        String referenceType, Long referenceId,
        String description, String paymentMethod,
        String externalTxnRef, String status,
        OffsetDateTime initiatedAt, OffsetDateTime completedAt
    ) {}

    public record TopupRequest(
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @Pattern(regexp = "(?i)RAZORPAY") String paymentMethod) {}

    public record TopupInitResult(
        String paymentUrl,
        String externalTxnRef,
        String status,
        String razorpayOrderId,
        String razorpayKeyId,
        BigDecimal amount,
        String currency
    ) {
        public TopupInitResult(String paymentUrl, String externalTxnRef, String status) {
            this(paymentUrl, externalTxnRef, status, externalTxnRef, null, null, null);
        }
    }

    public record ConfirmTopupRequest(String externalTxnRef) {}

    public record PayInvoiceRequest(Long walletId, @NotNull @Positive Long invoiceId,
                                    @NotNull @DecimalMin("0.01") BigDecimal amount) {}

    public record PayBookingRequest(Long walletId, @NotNull @Positive Long bookingId,
                                    @NotNull @DecimalMin("0.01") BigDecimal amount) {}

    public record SettleExpenseRequest(Long walletId, Long expenseId, BigDecimal amount) {}

    public record ApproveCreditLineRequest(Long walletId, BigDecimal amount, int repaymentDays) {}

    public record RefundRequest(String reason) {}

    public record CreditLineResponse(
        Long id, Long walletId, BigDecimal approvedAmount,
        BigDecimal drawnAmount, BigDecimal interestRatePct,
        int repaymentDays, String status, OffsetDateTime approvedAt, OffsetDateTime expiresAt
    ) {}
}
