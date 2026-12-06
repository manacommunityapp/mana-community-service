package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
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

class FinanceRegisterServiceTest {

    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final PaymentOrderRepository payments = mock(PaymentOrderRepository.class);
    private final FinanceRegisterService service = new FinanceRegisterService(mock(GeneralLedgerEntryRepository.class),
            invoices, payments, mock(CommunityResidentWalletRepository.class), mock(AppUserRepository.class));

    @Test
    @DisplayName("collections count each ledger payment once, plus full settlements outside the ledger")
    void collectionsDoNotDoubleCount() {
        LocalDateTime day = LocalDateTime.of(2026, 12, 3, 10, 0);
        Invoice partly = Invoice.builder().id(1L).invoiceNumber("A").totalAmount(new BigDecimal("1000"))
                .status("PAID").paidAt(day).build();
        Invoice direct = Invoice.builder().id(2L).invoiceNumber("B").totalAmount(new BigDecimal("700"))
                .status("PAID").paidAt(day).build();
        when(invoices.findByCommunityId(1L)).thenReturn(List.of(partly, direct));
        PaymentOrder first = PaymentOrder.builder().referenceId(1L).amount(new BigDecimal("1000"))
                .refundedAmount(BigDecimal.ZERO).gateway(PaymentGateway.MANUAL).status(PaymentOrderStatus.SUCCESS).build();
        first.setUpdatedAt(OffsetDateTime.of(day, ZoneOffset.UTC));
        when(payments.findByCommunityIdAndReferenceType(1L, PaymentReferenceType.MAINTENANCE_BILL)).thenReturn(List.of(first));

        var report = service.collections(1L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));

        assertThat(report.total()).isEqualByComparingTo("1700");
        assertThat(report.receipts()).hasSize(2);
        assertThatThrownBy(() -> service.dayBook(1L, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)))
                .isInstanceOf(InvalidInputException.class);
    }
}
