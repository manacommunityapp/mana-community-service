package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWallet;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.transactioncore.dto.*;
import com.manacommunity.api.transactioncore.entity.TransactionEscrow;
import com.manacommunity.api.transactioncore.entity.TransactionIntent;
import com.manacommunity.api.transactioncore.entity.TransactionSettlement;
import com.manacommunity.api.transactioncore.enums.EscrowReleaseCondition;
import com.manacommunity.api.transactioncore.enums.PaymentRail;
import com.manacommunity.api.transactioncore.enums.RefundDestination;
import com.manacommunity.api.transactioncore.enums.TransactionDomain;
import com.manacommunity.api.transactioncore.enums.TransactionIntentStatus;
import com.manacommunity.api.transactioncore.repository.TransactionEscrowRepository;
import com.manacommunity.api.transactioncore.repository.TransactionIntentRepository;
import com.manacommunity.api.transactioncore.repository.TransactionSettlementRepository;
import com.manacommunity.api.transactioncore.service.ManaTransactionCoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ManaTransactionCoreServiceTest {

    @Mock
    private TransactionIntentRepository intentRepository;
    @Mock
    private TransactionEscrowRepository escrowRepository;
    @Mock
    private TransactionSettlementRepository settlementRepository;
    @Mock
    private WalletEngine walletEngine;
    @Mock
    private AccountingEngine accountingEngine;
    @Mock
    private DocumentSequenceService documentSequenceService;
    @Mock
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private ManaTransactionCoreService transactionCoreService;

    private PaymentIntentRequest testRequest;

    @BeforeEach
    void setUp() {
        testRequest = PaymentIntentRequest.builder()
                .idempotencyKey("TEST-IDEM-001")
                .domain(TransactionDomain.GROUP_BUYING)
                .orderReferenceId("ORD-12345")
                .communityId(1L)
                .payerId(10L)
                .payerName("Sandeep Roy")
                .payerEmail("sandeep@example.com")
                .amount(new BigDecimal("1500.00"))
                .preferredRail(PaymentRail.UPI)
                .holdInEscrow(true)
                .escrowReleaseCondition(EscrowReleaseCondition.ON_DELIVERY_VERIFICATION)
                .splits(List.of(
                        PaymentSplit.builder()
                                .recipientType("VENDOR")
                                .recipientId(100L)
                                .amount(new BigDecimal("1500.00"))
                                .commissionAmount(new BigDecimal("75.00"))
                                .build()
                ))
                .build();
    }

    private PaymentIntentRequest walletOnlyRequest() {
        testRequest.setHoldInEscrow(false);
        testRequest.setWalletDeductionAmount(new BigDecimal("1500.00"));
        return testRequest;
    }

    private void ledgerAcceptsEntries() {
        when(accountingEngine.createAndPostJournalEntry(any())).thenReturn(
                com.manacommunity.api.cfbos.accounting.entity.JournalEntry.builder().id(1L).entryNumber("JE-1").build());
    }

    private static void assertUnavailable(org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(503, e.getStatusCode().value());
    }

    @Test
    void paymentsNeedingAnOutsideProviderAreRefused() {
        assertUnavailable(() -> transactionCoreService.createPaymentIntent(testRequest));

        verify(intentRepository, never()).save(any());
        verifyNoInteractions(walletEngine, escrowRepository);
    }

    @Test
    void aPaymentFullyFromTheWalletIsCapturedAtOnce() {
        when(intentRepository.findByIdempotencyKey("TEST-IDEM-001")).thenReturn(Optional.empty());
        when(intentRepository.save(any(TransactionIntent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        ledgerAcceptsEntries();

        PaymentIntentResponse response = transactionCoreService.createPaymentIntent(walletOnlyRequest());

        assertEquals(TransactionIntentStatus.CAPTURED, response.getStatus());
        assertEquals(new BigDecimal("1500.00"), response.getAmount());
        verify(walletEngine).debitWallet(eq(10L), eq(new BigDecimal("1500.00")),
                eq(WalletTransactionType.BILL_PAYMENT), anyString(), any(), anyString());
        verify(escrowRepository, never()).save(any());
        verify(accountingEngine).createAndPostJournalEntry(any());
    }

    @Test
    void repeatingTheSameRequestDoesNotChargeTwice() {
        TransactionIntent existing = TransactionIntent.builder()
                .intentId("TXN-EXISTING-01")
                .idempotencyKey("TEST-IDEM-001")
                .domain(TransactionDomain.GROUP_BUYING)
                .orderReferenceId("ORD-12345")
                .communityId(1L)
                .payerId(10L)
                .amount(new BigDecimal("1500.00"))
                .walletDeductionAmount(new BigDecimal("1500.00"))
                .status(TransactionIntentStatus.CAPTURED)
                .build();
        when(intentRepository.findByIdempotencyKey("TEST-IDEM-001")).thenReturn(Optional.of(existing));

        PaymentIntentResponse response = transactionCoreService.createPaymentIntent(walletOnlyRequest());

        assertEquals("TXN-EXISTING-01", response.getIntentId());
        verify(intentRepository, never()).save(any());
        verifyNoInteractions(walletEngine);
    }

    @Test
    void releasingEscrowIsRefusedUntilAPayoutProviderExists() {
        EscrowReleaseRequest release = EscrowReleaseRequest.builder()
                .intentId("TXN-TEST-RELEASE")
                .verificationCode("OTP-9988")
                .build();

        assertUnavailable(() -> transactionCoreService.releaseEscrow(release));
        verifyNoInteractions(escrowRepository, settlementRepository);
    }

    private TransactionIntent capturedPayment() {
        TransactionIntent intent = TransactionIntent.builder()
                .intentId("TXN-REFUND-001")
                .domain(TransactionDomain.GROUP_BUYING)
                .orderReferenceId("GB-ORDER-77")
                .payerId(15L)
                .amount(new BigDecimal("500.00"))
                .status(TransactionIntentStatus.CAPTURED)
                .build();
        when(intentRepository.findByIntentId("TXN-REFUND-001")).thenReturn(Optional.of(intent));
        return intent;
    }

    private static RefundRequest walletRefund(String amount) {
        return RefundRequest.builder()
                .intentId("TXN-REFUND-001")
                .refundAmount(new BigDecimal(amount))
                .destination(RefundDestination.WALLET_INSTANT)
                .reason("Order cancelled")
                .build();
    }

    @Test
    void aFullRefundGoesBackToTheWallet() {
        capturedPayment();
        when(escrowRepository.findByIntentId("TXN-REFUND-001")).thenReturn(Optional.empty());
        ledgerAcceptsEntries();

        RefundResult result = transactionCoreService.processRefund(walletRefund("500.00"));

        assertEquals(TransactionIntentStatus.REFUNDED, result.getStatus());
        verify(walletEngine).creditWallet(eq(15L), eq(new BigDecimal("500.00")),
                eq(WalletTransactionType.REFUND), anyString(), any(), anyString());
    }

    @Test
    void aPartialRefundIsRefused() {
        capturedPayment();

        assertThrows(IllegalArgumentException.class,
                () -> transactionCoreService.processRefund(walletRefund("100.00")));
        verifyNoInteractions(walletEngine);
    }

    @Test
    void testGetWalletBalance() {
        CfbosWallet wallet = CfbosWallet.builder()
                .residentId(10L)
                .balance(new BigDecimal("4500.50"))
                .build();

        when(walletEngine.getOrCreateWallet(10L)).thenReturn(wallet);

        BigDecimal balance = transactionCoreService.getWalletBalance(10L);
        assertEquals(new BigDecimal("4500.50"), balance);
    }
}
