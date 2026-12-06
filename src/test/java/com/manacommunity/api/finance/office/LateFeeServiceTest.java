package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Expense;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LateFeeServiceTest {

    private final CommunityBillingSettingsRepository settings = mock(CommunityBillingSettingsRepository.class);
    private final MaintenanceLateFeeRepository lateFees = mock(MaintenanceLateFeeRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceSettlementService settlement = mock(InvoiceSettlementService.class);
    private final LateFeeService service = new LateFeeService(settings, lateFees, invoices, settlement);
    private final LocalDate today = LocalDate.of(2026, 12, 20);
    private final AppUser resident = FinanceTestUsers.user(1, "RESIDENT", 5);
    private final AppUser office = FinanceTestUsers.user(2, "ADMIN", 5);

    private static CommunityBillingSettings rule(String type, String value, int grace, String cap) {
        return CommunityBillingSettings.builder().communityId(5L).lateFeeType(type).lateFeeValue(new BigDecimal(value))
                .lateFeeGraceDays(grace).lateFeeCap(cap == null ? null : new BigDecimal(cap)).lateFeeDueDays(10).build();
    }

    @Test
    @DisplayName("a fixed fee is the same whatever is owed; a percentage is of what is still owed, capped")
    void feeAmounts() {
        assertThat(LateFeeService.feeFor(rule("FIXED", "250", 0, null), new BigDecimal("9000"))).isEqualByComparingTo("250");
        assertThat(LateFeeService.feeFor(rule("PERCENT", "2", 0, null), new BigDecimal("3333.33"))).isEqualByComparingTo("66.67");
        assertThat(LateFeeService.feeFor(rule("PERCENT", "2", 0, "50"), new BigDecimal("9000"))).isEqualByComparingTo("50");
    }

    @Test
    @DisplayName("only open maintenance invoices past their grace period are candidates")
    void candidates() {
        CommunityBillingSettings rule = rule("FIXED", "100", 5, null);
        Invoice late = FinanceTestUsers.invoice(1, resident, 5, "1000", "UNPAID", today.minusDays(6));
        Invoice inGrace = FinanceTestUsers.invoice(2, resident, 5, "1000", "UNPAID", today.minusDays(5));
        Invoice paid = FinanceTestUsers.invoice(3, resident, 5, "1000", "PAID", today.minusDays(30));
        Invoice partial = FinanceTestUsers.invoice(4, resident, 5, "1000", "PARTIAL", today.minusDays(30));
        Invoice feeItself = FinanceTestUsers.invoice(5, resident, 5, "100", "UNPAID", today.minusDays(30));
        feeItself.setInvoiceNumber("LF-1-20261201");
        Invoice vendorBill = FinanceTestUsers.invoice(6, resident, 5, "1000", "UNPAID", today.minusDays(30));
        vendorBill.setExpense(mock(Expense.class));

        assertThat(LateFeeService.isCandidate(late, rule, today)).isTrue();
        assertThat(LateFeeService.isCandidate(partial, rule, today)).isTrue();
        assertThat(LateFeeService.isCandidate(inGrace, rule, today)).isFalse();
        assertThat(LateFeeService.isCandidate(paid, rule, today)).isFalse();
        assertThat(LateFeeService.isCandidate(feeItself, rule, today)).isFalse();
        assertThat(LateFeeService.isCandidate(vendorBill, rule, today)).isFalse();
    }

    @Test
    @DisplayName("assessing raises one fee invoice per overdue invoice, and not again for one already charged")
    void assessOnce() {
        Invoice late = FinanceTestUsers.invoice(1, resident, 5, "1000", "OVERDUE", today.minusDays(10));
        Invoice charged = FinanceTestUsers.invoice(2, resident, 5, "1000", "OVERDUE", today.minusDays(10));
        when(settings.findById(5L)).thenReturn(Optional.of(rule("PERCENT", "5", 0, null)));
        when(invoices.findByCommunityId(5L)).thenReturn(List.of(late, charged));
        when(settlement.outstanding(late)).thenReturn(new BigDecimal("600"));
        when(lateFees.existsBySourceInvoiceId(2L)).thenReturn(true);
        when(invoices.save(any())).thenAnswer(call -> {
            Invoice saved = call.getArgument(0);
            saved.setId(99L);
            return saved;
        });

        assertThat(service.assess(5L, today)).isEqualTo(1);
        verify(invoices).save(org.mockito.ArgumentMatchers.argThat((Invoice fee) ->
                fee.getInvoiceNumber().equals("LF-1-20261220") && fee.getTotalAmount().compareTo(new BigDecimal("30.00")) == 0
                        && fee.getDueDate().equals(today.plusDays(10)) && "UNPAID".equals(fee.getStatus())));
        verify(lateFees).save(org.mockito.ArgumentMatchers.argThat((MaintenanceLateFee row) ->
                row.getSourceInvoiceId() == 1L && row.getFeeInvoiceId() == 99L && row.getStatus() == MaintenanceLateFee.Status.ASSESSED));
    }

    @Test
    @DisplayName("a society with no late fee rule is never charged")
    void noRule() {
        when(settings.findById(5L)).thenReturn(Optional.of(rule("NONE", "0", 0, null)));
        assertThat(service.assess(5L, today)).isZero();
        verify(invoices, never()).save(any());
    }

    @Test
    @DisplayName("an unpaid late fee can be waived with a reason; a paid one cannot")
    void waive() {
        AppUser outsider = FinanceTestUsers.user(9, "ADMIN", 99);
        Invoice feeInvoice = FinanceTestUsers.invoice(50, resident, 5, "100", "UNPAID", today);
        MaintenanceLateFee fee = MaintenanceLateFee.builder().id(4L).communityId(5L).sourceInvoiceId(1L).feeInvoiceId(50L)
                .amount(new BigDecimal("100")).status(MaintenanceLateFee.Status.ASSESSED).build();
        when(lateFees.findById(4L)).thenReturn(Optional.of(fee));
        when(lateFees.save(any())).thenAnswer(call -> call.getArgument(0));
        when(invoices.findByIdAndCommunityId(50L, 5L)).thenReturn(Optional.of(feeInvoice));
        when(settlement.paid(50L)).thenReturn(BigDecimal.ZERO);

        assertThatThrownBy(() -> service.waive(office, 4L, " ")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.waive(outsider, 4L, "goodwill")).hasMessageContaining("MaintenanceLateFee");
        when(settlement.paid(50L)).thenReturn(new BigDecimal("40"));
        assertThatThrownBy(() -> service.waive(office, 4L, "goodwill")).hasMessageContaining("Refund");
        when(settlement.paid(50L)).thenReturn(BigDecimal.ZERO);

        MaintenanceLateFee waived = service.waive(office, 4L, "hospitalised");
        assertThat(waived.getStatus()).isEqualTo(MaintenanceLateFee.Status.WAIVED);
        assertThat(waived.getWaiveReason()).isEqualTo("hospitalised");
        assertThat(feeInvoice.getStatus()).isEqualTo("CANCELLED");
        assertThatThrownBy(() -> service.waive(office, 4L, "again")).hasMessageContaining("already waived");
    }
}
