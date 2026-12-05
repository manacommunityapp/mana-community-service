package com.manacommunity.api.tenancy.service;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantDuesCalculatorTest {

    @Mock InvoiceRepository invoiceRepository;
    @Mock BillingRunLineItemRepository lineItemRepository;
    @Mock AppUserRepository userRepository;
    @InjectMocks TenantDuesCalculator calculator;

    private static Invoice invoice(long id, String amount) {
        return Invoice.builder().id(id).totalAmount(new BigDecimal(amount)).status("UNPAID").build();
    }

    @Test
    @DisplayName("adds the flat's bills and the tenant's own, counting each invoice once")
    void sumsUnpaidInvoicesOnce() {
        TenantRecord tenant = TenantRecord.builder().communityId(5L).towerName("Tower A").flatNumber("302")
                .tenantPhone("9000000001").pendingDues(0).build();
        when(lineItemRepository.findUnpaidInvoicesForFlats(eq(5L), anyCollection()))
                .thenReturn(List.of(invoice(1, "4500"), invoice(2, "500")));
        when(userRepository.findByPhone("9000000001")).thenReturn(Optional.of(AppUser.builder().id(8L).build()));
        when(invoiceRepository.findUnpaidByResident(5L, 8L))
                .thenReturn(List.of(invoice(2, "500"), invoice(3, "100")));

        assertThat(calculator.outstanding(tenant)).isEqualByComparingTo("5100");
    }

    @Test
    @DisplayName("a bare flat number is never matched across towers")
    void labelsIncludeTheTower() {
        assertThat(TenantDuesCalculator.flatLabels("Tower A", "302")).containsExactly("TOWER A-302", "A-302");
        assertThat(TenantDuesCalculator.flatLabels("Tower A", "A-302")).containsExactly("A-302");
        assertThat(TenantDuesCalculator.flatLabels(null, "302")).containsExactly("302");
    }
}
