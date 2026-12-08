package com.manacommunity.api.finance.office;

import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgingReportServiceTest {

    InvoiceRepository invoices = mock(InvoiceRepository.class);
    InvoiceSettlementService settlement = mock(InvoiceSettlementService.class);
    AgingReportService report = new AgingReportService(invoices, settlement);
    LocalDate today = LocalDate.of(2026, 12, 7);

    AppUser office() {
        AppUser user = mock(AppUser.class);
        when(user.hasRole("ACCOUNTANT")).thenReturn(true);
        when(user.getCommunity()).thenReturn(Community.builder().id(5L).build());
        return user;
    }

    Invoice bill(long id, String flat, String total, LocalDate due, String status) {
        AppUser resident = mock(AppUser.class);
        when(resident.getFlatNo()).thenReturn(flat);
        when(resident.getFullName()).thenReturn("Owner of " + flat);
        Invoice invoice = new Invoice();
        invoice.setId(id);
        invoice.setResident(resident);
        invoice.setTotalAmount(new BigDecimal(total));
        invoice.setDueDate(due);
        invoice.setStatus(status);
        return invoice;
    }

    @Test
    void daysLateFallInTheRightBucket() {
        assertThat(new int[]{AgingReportService.bucket(-3), AgingReportService.bucket(0), AgingReportService.bucket(1),
                AgingReportService.bucket(30), AgingReportService.bucket(31), AgingReportService.bucket(60),
                AgingReportService.bucket(61), AgingReportService.bucket(90), AgingReportService.bucket(91)})
                .containsExactly(0, 0, 1, 1, 2, 2, 3, 3, 4);
    }

    @Test
    void flatsAreListedWorstFirstWithMoneyByAge() {
        Invoice old = bill(1, "A-1", "1000", today.minusDays(120), "OVERDUE");
        Invoice recent = bill(2, "A-1", "500", today.minusDays(10), "UNPAID");
        Invoice other = bill(3, "B-2", "3000", today.minusDays(40), "OVERDUE");
        Invoice future = bill(4, "C-3", "700", today.plusDays(5), "UNPAID");
        Invoice paid = bill(5, "D-4", "900", today.minusDays(200), "PAID");
        when(invoices.findByCommunityId(5L)).thenReturn(List.of(old, recent, other, future, paid));
        when(settlement.paidFor(any())).thenReturn(Map.of());

        AgingReportService.Aging all = report.aging(office(), today, false);
        assertThat(all.rows()).extracting(AgingReportService.Row::flat).containsExactly("A-1", "B-2", "C-3");
        AgingReportService.Row a1 = all.rows().get(0);
        assertThat(a1.over90()).isEqualByComparingTo("1000");
        assertThat(a1.days1to30()).isEqualByComparingTo("500");
        assertThat(a1.total()).isEqualByComparingTo("1500");
        assertThat(a1.oldestDue()).isEqualTo(today.minusDays(120));
        assertThat(all.total()).isEqualByComparingTo("5200");
        assertThat(all.notDue()).isEqualByComparingTo("700");

        AgingReportService.Aging overdue = report.aging(office(), today, true);
        assertThat(overdue.rows()).extracting(AgingReportService.Row::flat).containsExactly("A-1", "B-2");
        assertThat(overdue.total()).isEqualByComparingTo("4500");
    }

    @Test
    void openBillsAreListedOldestFirstWithWhatIsOwedOnEach_andCanBeLimitedToAMonth() {
        Invoice november = bill(1, "A-1", "1000", LocalDate.of(2026, 11, 15), "OVERDUE");
        Invoice december = bill(2, "B-2", "500", LocalDate.of(2026, 12, 20), "UNPAID");
        Invoice paid = bill(3, "C-3", "900", LocalDate.of(2026, 11, 1), "PAID");
        when(invoices.findByCommunityId(5L)).thenReturn(List.of(december, november, paid));
        when(settlement.paidFor(any())).thenReturn(Map.of(1L, new BigDecimal("400")));

        AgingReportService.Bills all = report.openBills(office(), null, today);
        assertThat(all.bills()).extracting(AgingReportService.Bill::flat).containsExactly("A-1", "B-2");
        assertThat(all.bills().get(0).owed()).isEqualByComparingTo("600");
        assertThat(all.bills().get(0).daysLate()).isEqualTo(22);
        assertThat(all.bills().get(1).daysLate()).isZero();
        assertThat(all.totalOwed()).isEqualByComparingTo("1100");

        AgingReportService.Bills onlyNovember = report.openBills(office(), java.time.YearMonth.of(2026, 11), today);
        assertThat(onlyNovember.bills()).extracting(AgingReportService.Bill::flat).containsExactly("A-1");
    }
}
