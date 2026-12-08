package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CanonicalLedgerPostingService")
class CanonicalLedgerPostingServiceTest {

    @Mock private AccountingEngine accountingEngine;
    @Mock private AccountRepository accountRepository;

    @InjectMocks
    private CanonicalLedgerPostingService service;

    private void stubCommunityAccount(Long communityId, String code) {
        lenient().when(accountRepository.findByCommunityIdAndCode(communityId, code))
                .thenReturn(Optional.of(Account.builder().code(code).communityId(communityId).build()));
    }

    @Test
    @DisplayName("routes payment capture to community-scoped bank, module revenue, and fee accounts")
    void routesPaymentCaptureWithCommunityAndFee() {
        stubCommunityAccount(7L, "1110");
        stubCommunityAccount(7L, "4200");
        stubCommunityAccount(7L, "4002");

        JournalEntry saved = JournalEntry.builder().id(99L).entryNumber("JE-99").build();
        when(accountingEngine.createAndPostJournalEntry(any())).thenReturn(saved);

        Optional<JournalEntry> result = service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L)
                .sourceModule(SourceModule.EVENTS)
                .sourceDocumentType("CASHFREE_ORDER")
                .sourceDocumentId(42L)
                .postingType(PostingType.PAYMENT_CAPTURED)
                .baseAmount(new BigDecimal("1000.00"))
                .feeAmount(new BigDecimal("25.00"))
                .entryDate(LocalDate.of(2026, 12, 8))
                .narration("Event ticket #42")
                .build());

        assertThat(result).contains(saved);
        ArgumentCaptor<JournalEntryRequest> captor = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(accountingEngine).createAndPostJournalEntry(captor.capture());
        JournalEntryRequest req = captor.getValue();
        assertThat(req.getCommunityId()).isEqualTo(7L);
        assertThat(req.getSourceModule()).isEqualTo(SourceModule.EVENTS);
        assertThat(req.getSourceDocumentType()).isEqualTo("CASHFREE_ORDER");
        assertThat(req.getSourceDocumentId()).isEqualTo(42L);
        assertThat(req.getLines()).hasSize(3);
        assertThat(req.getLines().get(0).getAccountCode()).isEqualTo("1110");
        assertThat(req.getLines().get(0).getDebitAmount()).isEqualByComparingTo("1025.00");
        assertThat(req.getLines().get(1).getAccountCode()).isEqualTo("4200");
        assertThat(req.getLines().get(1).getCreditAmount()).isEqualByComparingTo("1000.00");
        assertThat(req.getLines().get(2).getAccountCode()).isEqualTo("4002");
        assertThat(req.getLines().get(2).getCreditAmount()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("folds input tax into expense line when tax account 1310 is not configured")
    void foldsInputTaxWhenTaxAccountMissing() {
        stubCommunityAccount(3L, "5200");
        stubCommunityAccount(3L, "2000");

        when(accountingEngine.createAndPostJournalEntry(any()))
                .thenReturn(JournalEntry.builder().id(10L).entryNumber("JE-10").build());

        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(3L)
                .sourceModule(SourceModule.EVENTS)
                .sourceDocumentType("EVENT_INVOICE_ISSUED")
                .sourceDocumentId(55L)
                .postingType(PostingType.PAYABLE_INVOICE_ISSUED)
                .baseAmount(new BigDecimal("500.00"))
                .taxAmount(new BigDecimal("90.00"))
                .entryDate(LocalDate.of(2026, 12, 8))
                .narration("Sound vendor invoice")
                .build());

        ArgumentCaptor<JournalEntryRequest> captor = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(accountingEngine).createAndPostJournalEntry(captor.capture());
        JournalEntryRequest req = captor.getValue();
        assertThat(req.getLines()).hasSize(2);
        assertThat(req.getLines().get(0).getAccountCode()).isEqualTo("5200");
        assertThat(req.getLines().get(0).getDebitAmount()).isEqualByComparingTo("590.00");
        assertThat(req.getLines().get(1).getAccountCode()).isEqualTo("2000");
        assertThat(req.getLines().get(1).getCreditAmount()).isEqualByComparingTo("590.00");
    }

    @Test
    @DisplayName("skips cleanly when chart of accounts is not initialized")
    void skipsWhenAccountsMissing() {
        Optional<JournalEntry> result = service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(99L)
                .sourceModule(SourceModule.EXPENSE)
                .sourceDocumentType("FINANCE_BUSINESS_EXPENSE_INCURRED")
                .sourceDocumentId(1L)
                .postingType(PostingType.EXPENSE_INCURRED)
                .baseAmount(new BigDecimal("250.00"))
                .build());

        assertThat(result).isEmpty();
        verifyNoInteractions(accountingEngine);
    }

    @Test
    @DisplayName("rejects posting without communityId")
    void rejectsNullCommunity() {
        assertThatThrownBy(() -> service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .sourceModule(SourceModule.BILLING)
                .sourceDocumentType("FINANCE_INVOICE_ISSUED")
                .sourceDocumentId(1L)
                .postingType(PostingType.RECEIVABLE_INVOICE_ISSUED)
                .baseAmount(new BigDecimal("100.00"))
                .build()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("maps payment reference types to canonical source modules")
    void mapsPaymentReferenceTypes() {
        assertThat(CanonicalLedgerPostingService.toSourceModule(PaymentReferenceType.EVENT_REGISTRATION))
                .isEqualTo(SourceModule.EVENTS);
        assertThat(CanonicalLedgerPostingService.toSourceModule(PaymentReferenceType.SPORTS_REGISTRATION))
                .isEqualTo(SourceModule.SPORTS);
        assertThat(CanonicalLedgerPostingService.toSourceModule(PaymentReferenceType.AMENITY_BOOKING))
                .isEqualTo(SourceModule.RESOURCE_BOOKING);
        assertThat(CanonicalLedgerPostingService.toSourceModule(PaymentReferenceType.MARKETPLACE_ORDER))
                .isEqualTo(SourceModule.MARKETPLACE);
        assertThat(CanonicalLedgerPostingService.toSourceModule(PaymentReferenceType.FOOD_ORDER))
                .isEqualTo(SourceModule.MANA_FRESH);
        assertThat(CanonicalLedgerPostingService.toSourceModule(PaymentReferenceType.HOME_SERVICE))
                .isEqualTo(SourceModule.HOME_SERVICES);
        assertThat(CanonicalLedgerPostingService.toSourceModule(PaymentReferenceType.MAINTENANCE_BILL))
                .isEqualTo(SourceModule.MAINTENANCE);
    }
}
