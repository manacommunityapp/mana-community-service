package com.manacommunity.api.finance.office;

import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.finance.wallet.entity.CommunityResidentWallet;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdvanceSetOffServiceTest {

    private final CommunityResidentWalletRepository wallets = mock(CommunityResidentWalletRepository.class);
    private final CommunityWalletService walletService = mock(CommunityWalletService.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceSettlementService settlement = mock(InvoiceSettlementService.class);
    private final AdvanceSetOffService service = new AdvanceSetOffService(wallets, walletService, invoices, settlement,
            mock(CommunityBillingSettingsRepository.class));
    private final AppUser resident = FinanceTestUsers.user(1, "RESIDENT", 5);
    private final LocalDate today = LocalDate.of(2026, 12, 7);

    @Test
    @DisplayName("an advance is set against the oldest unpaid invoice first, then the next, until it runs out")
    void oldestFirst() {
        Invoice newer = FinanceTestUsers.invoice(2, resident, 5, "800", "UNPAID", today.minusDays(5));
        Invoice older = FinanceTestUsers.invoice(1, resident, 5, "700", "OVERDUE", today.minusDays(40));
        CommunityResidentWallet wallet = CommunityResidentWallet.builder().residentId(1L).communityId(5L).balance(new BigDecimal("1000")).build();
        when(wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(5L, BigDecimal.ZERO)).thenReturn(List.of(wallet));
        when(invoices.findUnpaidByResident(5L, 1L)).thenReturn(List.of(newer, older));
        when(walletService.getBalance(1L, 5L)).thenReturn(new BigDecimal("1000"));
        when(settlement.outstanding(older)).thenReturn(new BigDecimal("700"));
        when(settlement.outstanding(newer)).thenReturn(new BigDecimal("800"));

        AdvanceSetOffService.Result result = service.apply(5L);

        assertThat(result.applied()).isEqualByComparingTo("1000");
        assertThat(result.invoices()).isEqualTo(2);
        assertThat(result.residents()).isEqualTo(1);
        var order = inOrder(walletService, settlement);
        order.verify(walletService).payInvoicePortion(1L, 5L, 1L, new BigDecimal("700"));
        order.verify(settlement).record(older, new BigDecimal("700"), PaymentGateway.WALLET, 1L);
        order.verify(walletService).payInvoicePortion(1L, 5L, 2L, new BigDecimal("300"));
        order.verify(settlement).record(newer, new BigDecimal("300"), PaymentGateway.WALLET, 1L);
    }

    @Test
    @DisplayName("nothing is applied when no invoice is owed, and a fully covered invoice takes only what it owes")
    void nothingToApply() {
        Invoice paidUp = FinanceTestUsers.invoice(3, resident, 5, "500", "PARTIAL", today.minusDays(2));
        CommunityResidentWallet wallet = CommunityResidentWallet.builder().residentId(1L).communityId(5L).balance(new BigDecimal("5000")).build();
        when(wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(5L, BigDecimal.ZERO)).thenReturn(List.of(wallet));
        when(invoices.findUnpaidByResident(5L, 1L)).thenReturn(List.of(paidUp));
        when(walletService.getBalance(1L, 5L)).thenReturn(new BigDecimal("5000"));
        when(settlement.outstanding(paidUp)).thenReturn(BigDecimal.ZERO);

        AdvanceSetOffService.Result result = service.apply(5L);

        assertThat(result.applied()).isEqualByComparingTo("0");
        assertThat(result.residents()).isZero();
        verify(walletService, never()).payInvoicePortion(any(), any(), any(), any());
        verify(settlement, never()).record(any(), any(), any(), any());
    }
}
