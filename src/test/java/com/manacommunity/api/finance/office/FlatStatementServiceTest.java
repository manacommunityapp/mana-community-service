package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.wallet.entity.CommunityResidentWallet;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlatStatementServiceTest {

    InvoiceRepository invoices = mock(InvoiceRepository.class);
    PaymentOrderRepository orders = mock(PaymentOrderRepository.class);
    SocietyDepositRepository deposits = mock(SocietyDepositRepository.class);
    CommunityResidentWalletRepository wallets = mock(CommunityResidentWalletRepository.class);
    FlatStatementService service = new FlatStatementService(invoices, orders, deposits, wallets);

    AppUser office() {
        AppUser user = mock(AppUser.class);
        when(user.hasRole("ACCOUNTANT")).thenReturn(true);
        when(user.getCommunity()).thenReturn(Community.builder().id(5L).build());
        return user;
    }

    @Test
    void billsPaymentsAndDepositsAreListedInOrderWithARunningBalance() {
        AppUser resident = mock(AppUser.class);
        when(resident.getId()).thenReturn(20L);
        when(resident.getFlatNo()).thenReturn("A-1");
        Invoice bill = new Invoice();
        bill.setId(1L);
        bill.setInvoiceNumber("INV-1");
        bill.setResident(resident);
        bill.setTotalAmount(new BigDecimal("3000"));
        bill.setGeneratedAt(LocalDateTime.of(2026, 11, 1, 9, 0));
        Invoice other = new Invoice();
        other.setId(2L);
        AppUser neighbour = mock(AppUser.class);
        when(neighbour.getFlatNo()).thenReturn("B-2");
        other.setResident(neighbour);
        other.setTotalAmount(new BigDecimal("999"));
        when(invoices.findByCommunityId(5L)).thenReturn(List.of(bill, other));

        PaymentOrder paid = PaymentOrder.builder().amount(new BigDecimal("1200")).status(PaymentOrderStatus.SUCCESS)
                .gateway(PaymentGateway.MANUAL).createdAt(OffsetDateTime.of(2026, 11, 10, 10, 0, 0, 0, ZoneOffset.UTC)).build();
        PaymentOrder failed = PaymentOrder.builder().amount(new BigDecimal("500")).status(PaymentOrderStatus.FAILED)
                .gateway(PaymentGateway.CASHFREE).createdAt(OffsetDateTime.of(2026, 11, 11, 10, 0, 0, 0, ZoneOffset.UTC)).build();
        when(orders.findByReferenceTypeAndReferenceId(PaymentReferenceType.MAINTENANCE_BILL, 1L)).thenReturn(List.of(paid, failed));

        when(deposits.findByCommunityIdOrderByReceivedOnDescIdDesc(5L)).thenReturn(List.of(
                SocietyDeposit.builder().flatNumber("a-1").kind("MOVE_IN").amount(new BigDecimal("10000"))
                        .receivedOn(LocalDate.of(2026, 10, 15)).status(SocietyDeposit.Status.HELD).build(),
                SocietyDeposit.builder().flatNumber("C-3").kind("SECURITY").amount(new BigDecimal("5000"))
                        .receivedOn(LocalDate.of(2026, 10, 1)).status(SocietyDeposit.Status.HELD).build()));
        CommunityResidentWallet wallet = new CommunityResidentWallet();
        wallet.setResidentId(20L);
        wallet.setBalance(new BigDecimal("400"));
        when(wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(5L, BigDecimal.ZERO)).thenReturn(List.of(wallet));

        FlatStatementService.Statement statement = service.forFlat(office(), " a-1 ", null, null);

        assertThat(statement.lines()).extracting(FlatStatementService.Line::kind).containsExactly("DEPOSIT", "BILL", "PAYMENT");
        assertThat(statement.lines().get(2).balance()).isEqualByComparingTo("1800");
        assertThat(statement.billed()).isEqualByComparingTo("3000");
        assertThat(statement.received()).isEqualByComparingTo("1200");
        assertThat(statement.owed()).isEqualByComparingTo("1800");
        assertThat(statement.advance()).isEqualByComparingTo("400");
        assertThat(statement.depositsHeld()).isEqualByComparingTo("10000");

        FlatStatementService.Statement november = service.forFlat(office(), "A-1", LocalDate.of(2026, 11, 5), null);
        assertThat(november.lines()).extracting(FlatStatementService.Line::kind).containsExactly("PAYMENT");
        assertThat(november.lines().get(0).balance()).isEqualByComparingTo("1800");
    }

    @Test
    void aFlatMustBeNamed() {
        assertThatThrownBy(() -> service.forFlat(office(), " ", null, null)).isInstanceOf(InvalidInputException.class);
    }
}
