package com.manacommunity.api.transactioncore.listener;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Posts a double-entry journal after a gateway payment is confirmed.
 *
 * <p>Runs AFTER_COMMIT so a ledger failure can never roll back the payment.
 * Configure account codes in application.properties:
 *   app.cfbos.ledger.bank-account-code (default "1001")
 *   app.cfbos.ledger.income-account-code (default "4001")
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentLedgerPostingListener {

    private final AccountingEngine accountingEngine;
    private final AccountRepository accountRepository;
    private final PaymentOrderRepository paymentOrderRepository;

    @Autowired(required = false)
    private CanonicalLedgerPostingService canonicalPostingService;

    @Autowired(required = false)
    private com.manacommunity.api.socialcircle.repository.KittyPartyVendorBookingRepository kittyVendorBookingRepo;

    @Autowired(required = false)
    private com.manacommunity.api.socialcircle.repository.KittyPartyExpenseShareRepository kittyExpenseShareRepo;

    @Value("${app.cfbos.ledger.bank-account-code:1110}")
    private String bankAccountCode;

    @Value("${app.cfbos.ledger.income-account-code:4001}")
    private String incomeAccountCode;

    @Value("${app.cfbos.ledger.fee-income-account-code:4002}")
    private String feeIncomeAccountCode;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentCaptured(GatewayPaymentCapturedEvent event) {
        try {
            var orderOpt = paymentOrderRepository.findById(event.getInternalOrderId()).filter(event::refersTo);
            if (orderOpt.isPresent() && canonicalPostingService != null && orderOpt.get().getCommunityId() != null) {
                var order = orderOpt.get();
                BigDecimal baseAmount = order.getAmount() != null ? order.getAmount() : event.getAmount();
                BigDecimal convenienceFee = order.getConvenienceFeeAmount() != null
                        ? order.getConvenienceFeeAmount() : BigDecimal.ZERO;
                SourceModule sourceModule = CanonicalLedgerPostingService.toSourceModule(order.getReferenceType());
                boolean clearReceivable = order.getReferenceType() == PaymentReferenceType.MAINTENANCE_BILL;

                var postedOpt = canonicalPostingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                        .communityId(order.getCommunityId())
                        .sourceModule(sourceModule)
                        .sourceDocumentType(event.getGateway().name() + "_ORDER")
                        .sourceDocumentId(event.getInternalOrderId())
                        .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                        .paymentChannel(order.getGateway() == PaymentGateway.MANUAL
                                ? FinancialPostingCommand.PaymentChannel.CASH
                                : FinancialPostingCommand.PaymentChannel.BANK)
                        .baseAmount(baseAmount)
                        .feeAmount(convenienceFee)
                        .entryDate(LocalDate.now())
                        .narration(event.getNarration())
                        .clearReceivable(clearReceivable)
                        .creditWalletLiability(order.getReferenceType() == PaymentReferenceType.MANA_PAY_TOPUP)
                        .build());
                postedOpt.ifPresent(je -> linkJournalEntryToSocialCircle(order, je.getId()));
                return;
            }

            // A wallet top-up is never booked as income; without the canonical ledger it is left unposted.
            if (orderOpt.isPresent() && orderOpt.get().getReferenceType() == PaymentReferenceType.MANA_PAY_TOPUP) {
                log.info("[LEDGER] Mana Pay top-up order {} not posted: canonical ledger not available", event.getGatewayOrderId());
                return;
            }

            // Legacy fallback when no matching PaymentOrder / communityId is present.
            if (accountRepository.findByCommunityIdIsNullAndCode(bankAccountCode).isEmpty()) {
                log.warn("[LEDGER] Bank account code '{}' not found — skipping ledger posting for order {}",
                        bankAccountCode, event.getGatewayOrderId());
                return;
            }
            if (accountRepository.findByCommunityIdIsNullAndCode(incomeAccountCode).isEmpty()) {
                log.warn("[LEDGER] Income account code '{}' not found — skipping ledger posting for order {}",
                        incomeAccountCode, event.getGatewayOrderId());
                return;
            }

            BigDecimal grossAmount = orderOpt.map(o -> o.getGrossAmount() != null
                    ? o.getGrossAmount() : o.getAmount()).orElse(event.getAmount());
            BigDecimal convenienceFee = orderOpt.map(o -> o.getConvenienceFeeAmount() != null
                    ? o.getConvenienceFeeAmount() : BigDecimal.ZERO).orElse(BigDecimal.ZERO);

            List<JournalEntryRequest.LineRequest> lines = new ArrayList<>();
            // Debit bank/wallet for gross amount collected
            lines.add(JournalEntryRequest.LineRequest.builder()
                    .accountCode(bankAccountCode)
                    .debitAmount(grossAmount)
                    .creditAmount(BigDecimal.ZERO)
                    .narration("Gateway receipt: " + event.getGatewayPaymentId())
                    .build());
            // Credit income account for the base amount
            lines.add(JournalEntryRequest.LineRequest.builder()
                    .accountCode(incomeAccountCode)
                    .debitAmount(BigDecimal.ZERO)
                    .creditAmount(event.getAmount())
                    .narration("Payment income: " + event.getGatewayOrderId())
                    .build());
            // Credit fee income account separately if a convenience fee was charged
            if (convenienceFee.compareTo(BigDecimal.ZERO) > 0
                    && accountRepository.findByCommunityIdIsNullAndCode(feeIncomeAccountCode).isPresent()) {
                lines.add(JournalEntryRequest.LineRequest.builder()
                        .accountCode(feeIncomeAccountCode)
                        .debitAmount(BigDecimal.ZERO)
                        .creditAmount(convenienceFee)
                        .narration("Convenience fee: " + event.getGatewayOrderId())
                        .build());
            }

            JournalEntryRequest request = JournalEntryRequest.builder()
                    .entryDate(LocalDate.now())
                    .narration(event.getNarration())
                    .sourceModule(SourceModule.PAYMENT)
                    .sourceDocumentType(event.getGateway().name() + "_ORDER")
                    .sourceDocumentId(event.getInternalOrderId())
                    .lines(lines)
                    .build();

            accountingEngine.createAndPostJournalEntry(request);
            log.info("[LEDGER] Posted journal for {} order={} amount={}",
                    event.getGateway(), event.getGatewayOrderId(), event.getAmount());

        } catch (Exception e) {
            // Ledger failures are logged but must never affect payment status.
            log.error("[LEDGER] Failed to post journal for {} order={}: {}",
                    event.getGateway(), event.getGatewayOrderId(), e.getMessage(), e);
        }
    }

    private void linkJournalEntryToSocialCircle(com.manacommunity.api.payments.entity.PaymentOrder order, Long journalEntryId) {
        if (order.getReferenceType() == PaymentReferenceType.KITTY_VENDOR_BOOKING && kittyVendorBookingRepo != null) {
            kittyVendorBookingRepo.findById(order.getReferenceId()).ifPresent(booking -> {
                booking.setJournalEntryId(journalEntryId);
                kittyVendorBookingRepo.save(booking);
            });
        } else if (order.getReferenceType() == PaymentReferenceType.KITTY_EXPENSE_SHARE && kittyExpenseShareRepo != null) {
            kittyExpenseShareRepo.findById(order.getReferenceId()).ifPresent(share -> {
                share.setJournalEntryId(journalEntryId);
                kittyExpenseShareRepo.save(share);
            });
        }
    }
}
