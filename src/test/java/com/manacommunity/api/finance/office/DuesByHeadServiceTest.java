package com.manacommunity.api.finance.office;

import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.BillingRunLineItem;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DuesByHeadServiceTest {

    InvoiceRepository invoices = mock(InvoiceRepository.class);
    BillingRunLineItemRepository lines = mock(BillingRunLineItemRepository.class);
    InvoiceSettlementService settlement = mock(InvoiceSettlementService.class);
    com.manacommunity.api.payments.repository.PaymentOrderRepository orders =
            mock(com.manacommunity.api.payments.repository.PaymentOrderRepository.class);
    DuesByHeadService service = new DuesByHeadService(invoices, lines, settlement, orders);

    AppUser office() {
        AppUser user = mock(AppUser.class);
        when(user.hasRole("ACCOUNTANT")).thenReturn(true);
        when(user.getCommunity()).thenReturn(Community.builder().id(5L).build());
        return user;
    }

    Invoice bill(long id, String flat, String total) {
        AppUser resident = mock(AppUser.class);
        when(resident.getFlatNo()).thenReturn(flat);
        Invoice i = new Invoice();
        i.setId(id);
        i.setResident(resident);
        i.setTotalAmount(new BigDecimal(total));
        i.setStatus("UNPAID");
        return i;
    }

    BillingRunLineItem breakdown(Invoice invoice) {
        BillingRunLineItem l = new BillingRunLineItem();
        l.setInvoice(invoice);
        l.setMaintenanceAmount(new BigDecimal("700"));
        l.setSinkingFund(new BigDecimal("100"));
        l.setWaterCharges(new BigDecimal("100"));
        l.setParkingCharges(BigDecimal.ZERO);
        l.setPenaltyAmount(BigDecimal.ZERO);
        l.setCgst(new BigDecimal("50"));
        l.setSgst(new BigDecimal("50"));
        l.setTotalAmount(new BigDecimal("1000"));
        return l;
    }

    @Test
    void aWholeUnpaidBillSplitsIntoItsHeads() {
        Map<String, BigDecimal> split = DuesByHeadService.split(new BigDecimal("1000"), breakdown(bill(1, "A-1", "1000")));
        assertThat(split.get("Maintenance")).isEqualByComparingTo("700");
        assertThat(split.get("Sinking fund")).isEqualByComparingTo("100");
        assertThat(split.get("GST")).isEqualByComparingTo("100");
        assertThat(split.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1000");
    }

    @Test
    void aPartPaidBillSplitsInTheSameProportionsAndStillAddsUpExactly() {
        Map<String, BigDecimal> split = DuesByHeadService.split(new BigDecimal("333.33"), breakdown(bill(1, "A-1", "1000")));
        assertThat(split.get("Maintenance")).isEqualByComparingTo("233.34");
        assertThat(split.get("Sinking fund")).isEqualByComparingTo("33.33");
        assertThat(split.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("333.33");
    }

    @Test
    void aBillWithNoBreakdownIsShownAsSuch() {
        Map<String, BigDecimal> split = DuesByHeadService.split(new BigDecimal("500"), null);
        assertThat(split.get("No breakdown")).isEqualByComparingTo("500");
    }

    @Test
    void theReportTotalsByHeadAndByFlat() {
        Invoice a = bill(1, "A-1", "1000");
        Invoice b = bill(2, "B-2", "400");
        when(invoices.findByCommunityId(5L)).thenReturn(List.of(a, b));
        when(settlement.paidFor(any())).thenReturn(Map.of());
        when(lines.findByInvoiceIdIn(any())).thenReturn(List.of(breakdown(a)));

        DuesByHeadService.Report report = service.report(office());
        assertThat(report.total()).isEqualByComparingTo("1400");
        assertThat(report.byHead().get("Maintenance")).isEqualByComparingTo("700");
        assertThat(report.byHead().get("No breakdown")).isEqualByComparingTo("400");
        assertThat(report.flats()).extracting(DuesByHeadService.FlatHeads::flat).containsExactly("A-1", "B-2");
    }

    @Test
    void collectionsInADateRangeAreSplitByHeadAndFailedOrOutOfRangePaymentsAreLeftOut() {
        Invoice a = bill(1, "A-1", "1000");
        when(invoices.findByCommunityId(5L)).thenReturn(List.of(a));
        when(lines.findByInvoiceIdIn(any())).thenReturn(List.of(breakdown(a)));
        java.time.OffsetDateTime inRange = java.time.OffsetDateTime.of(2026, 11, 10, 10, 0, 0, 0, java.time.ZoneOffset.UTC);
        com.manacommunity.api.payments.entity.PaymentOrder good = com.manacommunity.api.payments.entity.PaymentOrder.builder()
                .amount(new BigDecimal("500")).status(com.manacommunity.api.payments.model.PaymentOrderStatus.SUCCESS).createdAt(inRange).build();
        com.manacommunity.api.payments.entity.PaymentOrder failed = com.manacommunity.api.payments.entity.PaymentOrder.builder()
                .amount(new BigDecimal("900")).status(com.manacommunity.api.payments.model.PaymentOrderStatus.FAILED).createdAt(inRange).build();
        com.manacommunity.api.payments.entity.PaymentOrder early = com.manacommunity.api.payments.entity.PaymentOrder.builder()
                .amount(new BigDecimal("300")).status(com.manacommunity.api.payments.model.PaymentOrderStatus.SUCCESS)
                .createdAt(inRange.minusDays(60)).build();
        when(orders.findByReferenceTypeAndReferenceId(com.manacommunity.api.payments.model.PaymentReferenceType.MAINTENANCE_BILL, 1L))
                .thenReturn(List.of(good, failed, early));

        DuesByHeadService.Report report = service.collections(office(), java.time.LocalDate.of(2026, 11, 1), java.time.LocalDate.of(2026, 11, 30));
        assertThat(report.total()).isEqualByComparingTo("500");
        assertThat(report.byHead().get("Maintenance")).isEqualByComparingTo("350");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.collections(office(), java.time.LocalDate.of(2026, 12, 1), java.time.LocalDate.of(2026, 11, 1)))
                .hasMessageContaining("end date");
    }
}
