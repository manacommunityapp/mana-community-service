package com.manacommunity.api.finance.wallet;

import com.manacommunity.api.finance.wallet.entity.CommunityResidentWallet;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.finance.wallet.repository.CommunityWalletCreditLineRepository;
import com.manacommunity.api.finance.wallet.repository.CommunityWalletTransactionRepository;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.platform.audit.AuditJournalService;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MaintenanceAdvanceTest {

    private final CommunityResidentWalletRepository wallets = mock(CommunityResidentWalletRepository.class);
    private final CommunityWalletTransactionRepository transactions = mock(CommunityWalletTransactionRepository.class);
    private final CommunityWalletCreditLineRepository credit = mock(CommunityWalletCreditLineRepository.class);
    private CommunityWalletService service;
    private CommunityResidentWallet wallet;

    @BeforeEach
    void setUp() {
        service = new CommunityWalletService(wallets, transactions, credit, mock(AuditJournalService.class), null);
        ReflectionTestUtils.setField(service, "entityManager", mock(EntityManager.class));
        wallet = CommunityResidentWallet.builder().id(1L).residentId(5L).communityId(7L)
                .balance(new BigDecimal("1000.00")).build();
        when(wallets.findByResidentIdAndCommunityId(5L, 7L)).thenReturn(Optional.of(wallet));
        when(wallets.save(any())).thenAnswer(call -> call.getArgument(0));
        when(transactions.save(any())).thenAnswer(call -> call.getArgument(0));
        when(credit.findByWalletIdAndStatus(1L, "ACTIVE")).thenReturn(List.of());
        service.keepForMaintenance(5L, 7L, new BigDecimal("600.00"));
    }

    @Test
    @DisplayName("money kept for maintenance cannot be spent on anything else")
    void otherSpendingUsesOnlyTheGeneralAdvance() {
        assertThatThrownBy(() -> service.payMeterRecharge(5L, 7L, 3L, new BigDecimal("500.00")))
                .isInstanceOf(IllegalStateException.class);

        service.payMeterRecharge(5L, 7L, 3L, new BigDecimal("400.00"));

        assertThat(wallet.getBalance()).isEqualByComparingTo("600.00");
        assertThat(wallet.maintenanceAdvance()).isEqualByComparingTo("600.00");
        assertThat(wallet.generalAdvance()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("keeping more than the wallet holds is refused")
    void cannotKeepMoreThanHeld() {
        assertThatThrownBy(() -> service.keepForMaintenance(5L, 7L, new BigDecimal("1000.01")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(wallet.maintenanceAdvance()).isEqualByComparingTo("600.00");
    }

    @Test
    @DisplayName("a maintenance bill uses the maintenance advance first, then the general one")
    void billsUseMaintenanceFirst() {
        AppUser resident = new AppUser();
        resident.setId(5L);
        Invoice invoice = Invoice.builder().resident(resident).build();
        InvoiceRepository invoices = mock(InvoiceRepository.class);
        when(invoices.findByIdAndCommunityId(9L, 7L)).thenReturn(Optional.of(invoice));
        ReflectionTestUtils.setField(service, "invoiceRepository", invoices);

        service.payInvoicePortion(5L, 7L, 9L, new BigDecimal("500.00"));
        assertThat(wallet.maintenanceAdvance()).isEqualByComparingTo("100.00");
        assertThat(wallet.generalAdvance()).isEqualByComparingTo("400.00");

        service.payInvoicePortion(5L, 7L, 9L, new BigDecimal("300.00"));
        assertThat(wallet.maintenanceAdvance()).isEqualByComparingTo("0");
        assertThat(wallet.generalAdvance()).isEqualByComparingTo("200.00");
    }
}
