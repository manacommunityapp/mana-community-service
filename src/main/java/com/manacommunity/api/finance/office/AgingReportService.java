package com.manacommunity.api.finance.office;

import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Who owes what, and for how long: the defaulters list, with money grouped by how late it is. */
@Service
@RequiredArgsConstructor
public class AgingReportService {

    private static final Set<String> OPEN = Set.of("UNPAID", "OVERDUE", "PARTIAL");
    private static final String NO_FLAT = "(no flat)";

    private final InvoiceRepository invoices;
    private final InvoiceSettlementService settlement;

    public record Row(String flat, String resident, BigDecimal notDue, BigDecimal days1to30, BigDecimal days31to60,
                      BigDecimal days61to90, BigDecimal over90, BigDecimal total, LocalDate oldestDue, int openInvoices) {
    }

    public record Aging(LocalDate asOn, BigDecimal notDue, BigDecimal days1to30, BigDecimal days31to60,
                        BigDecimal days61to90, BigDecimal over90, BigDecimal total, List<Row> rows) {
    }

    /** Which bucket a balance falls in, given how many days past its due date it is (zero or less is not yet due). */
    static int bucket(long daysLate) {
        if (daysLate <= 0) return 0;
        if (daysLate <= 30) return 1;
        if (daysLate <= 60) return 2;
        if (daysLate <= 90) return 3;
        return 4;
    }

    /** Flats with something overdue, the worst first; set {@code onlyOverdue} to leave out bills not yet due. */
    @Transactional(readOnly = true)
    public Aging aging(AppUser office, LocalDate asOn, boolean onlyOverdue) {
        Long communityId = FinanceOffice.require(office);
        List<Invoice> open = invoices.findByCommunityId(communityId).stream()
                .filter(i -> i.getStatus() != null && OPEN.contains(i.getStatus()))
                .toList();
        Map<Long, BigDecimal> paid = settlement.paidFor(open);

        Map<String, BigDecimal[]> byFlat = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, String> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, LocalDate> oldest = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Integer> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        for (Invoice invoice : open) {
            BigDecimal owed = InvoiceSettlementService.owed(invoice, paid.getOrDefault(invoice.getId(), BigDecimal.ZERO));
            if (owed.signum() <= 0) continue;
            long late = invoice.getDueDate() == null ? 0 : ChronoUnit.DAYS.between(invoice.getDueDate(), asOn);
            int bucket = bucket(late);
            if (onlyOverdue && bucket == 0) continue;
            String flat = flatOf(invoice.getResident());
            BigDecimal[] amounts = byFlat.computeIfAbsent(flat, k -> zeros());
            amounts[bucket] = amounts[bucket].add(owed);
            counts.merge(flat, 1, Integer::sum);
            if (invoice.getResident() != null && invoice.getResident().getFullName() != null) {
                names.putIfAbsent(flat, invoice.getResident().getFullName());
            }
            if (invoice.getDueDate() != null) {
                oldest.merge(flat, invoice.getDueDate(), (a, b) -> a.isBefore(b) ? a : b);
            }
        }

        BigDecimal[] totals = zeros();
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, BigDecimal[]> e : byFlat.entrySet()) {
            BigDecimal[] a = e.getValue();
            BigDecimal total = a[0].add(a[1]).add(a[2]).add(a[3]).add(a[4]);
            rows.add(new Row(e.getKey(), names.get(e.getKey()), a[0], a[1], a[2], a[3], a[4], total,
                    oldest.get(e.getKey()), counts.getOrDefault(e.getKey(), 0)));
            for (int i = 0; i < 5; i++) totals[i] = totals[i].add(a[i]);
        }
        rows.sort(Comparator.comparing((Row r) -> r.over90().add(r.days61to90())).reversed()
                .thenComparing(Comparator.comparing(Row::total).reversed()));
        BigDecimal grand = totals[0].add(totals[1]).add(totals[2]).add(totals[3]).add(totals[4]);
        return new Aging(asOn, totals[0], totals[1], totals[2], totals[3], totals[4], grand, rows);
    }

    public record Bill(Long id, String invoiceNumber, String flat, String resident, LocalDate dueDate, long daysLate,
                       BigDecimal total, BigDecimal paid, BigDecimal owed, String status) {
    }

    public record Bills(BigDecimal totalOwed, int count, List<Bill> bills) {
    }

    /** Every unpaid bill, one per line: oldest due first, optionally only those due in one month. */
    @Transactional(readOnly = true)
    public Bills openBills(AppUser office, java.time.YearMonth dueIn, LocalDate asOn) {
        Long communityId = FinanceOffice.require(office);
        List<Invoice> open = invoices.findByCommunityId(communityId).stream()
                .filter(i -> i.getStatus() != null && OPEN.contains(i.getStatus()))
                .filter(i -> dueIn == null || (i.getDueDate() != null && java.time.YearMonth.from(i.getDueDate()).equals(dueIn)))
                .toList();
        Map<Long, BigDecimal> paid = settlement.paidFor(open);
        List<Bill> bills = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Invoice invoice : open) {
            BigDecimal received = paid.getOrDefault(invoice.getId(), BigDecimal.ZERO);
            BigDecimal owed = InvoiceSettlementService.owed(invoice, received);
            if (owed.signum() <= 0) continue;
            long late = invoice.getDueDate() == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(invoice.getDueDate(), asOn));
            bills.add(new Bill(invoice.getId(), invoice.getInvoiceNumber(), flatOf(invoice.getResident()),
                    invoice.getResident() != null ? invoice.getResident().getFullName() : null, invoice.getDueDate(), late,
                    invoice.getTotalAmount() == null ? BigDecimal.ZERO : invoice.getTotalAmount(), received, owed, invoice.getStatus()));
            total = total.add(owed);
        }
        bills.sort(Comparator.comparing(Bill::dueDate, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Bill::flat));
        return new Bills(total, bills.size(), bills);
    }

    private static BigDecimal[] zeros() {
        return new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
    }

    private static String flatOf(AppUser resident) {
        return resident == null || resident.getFlatNo() == null || resident.getFlatNo().isBlank()
                ? NO_FLAT : resident.getFlatNo().trim();
    }
}
