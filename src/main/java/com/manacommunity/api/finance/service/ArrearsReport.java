package com.manacommunity.api.finance.service;

import com.manacommunity.api.model.Invoice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Unpaid maintenance per account, split by how long it has been overdue. */
public final class ArrearsReport {

    private ArrearsReport() {
    }

    public record Row(Long residentId, String residentName, String flatNumber, int openInvoices,
                      BigDecimal outstanding, BigDecimal notYetDue, BigDecimal days1To30, BigDecimal days31To60,
                      BigDecimal days61To90, BigDecimal over90Days, LocalDate oldestDueDate) {
    }

    public record Report(BigDecimal totalOutstanding, BigDecimal totalOverdue, List<Row> rows) {
    }

    /** What remains unpaid on the same account's invoices raised before this one, in the same community. */
    public static BigDecimal before(Invoice invoice, List<Invoice> account, Map<Long, BigDecimal> paid) {
        if (invoice.getGeneratedAt() == null) {
            return BigDecimal.ZERO;
        }
        return account.stream()
                .filter(i -> !i.getId().equals(invoice.getId()) && !"CANCELLED".equalsIgnoreCase(i.getStatus()))
                .filter(i -> i.getGeneratedAt() != null && i.getGeneratedAt().isBefore(invoice.getGeneratedAt()))
                .filter(i -> sameCommunity(i, invoice))
                .map(i -> InvoiceSettlementService.owed(i, paid.get(i.getId())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static boolean sameCommunity(Invoice a, Invoice b) {
        return a.getCommunity() == null || b.getCommunity() == null
                || a.getCommunity().getId().equals(b.getCommunity().getId());
    }

    public static Report of(List<Invoice> invoices, Map<Long, BigDecimal> paid, LocalDate today) {
        Map<Long, List<Invoice>> byResident = new LinkedHashMap<>();
        invoices.stream()
                .filter(i -> i.getResident() != null && !"CANCELLED".equalsIgnoreCase(i.getStatus()))
                .filter(i -> InvoiceSettlementService.owed(i, paid.get(i.getId())).signum() > 0)
                .forEach(i -> byResident.computeIfAbsent(i.getResident().getId(), id -> new ArrayList<>()).add(i));

        List<Row> rows = byResident.entrySet().stream().map(entry -> {
            BigDecimal[] buckets = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
            LocalDate oldest = null;
            for (Invoice i : entry.getValue()) {
                long late = i.getDueDate() == null ? 0 : ChronoUnit.DAYS.between(i.getDueDate(), today);
                int bucket = late <= 0 ? 0 : late <= 30 ? 1 : late <= 60 ? 2 : late <= 90 ? 3 : 4;
                buckets[bucket] = buckets[bucket].add(InvoiceSettlementService.owed(i, paid.get(i.getId())));
                if (i.getDueDate() != null && (oldest == null || i.getDueDate().isBefore(oldest))) {
                    oldest = i.getDueDate();
                }
            }
            BigDecimal total = buckets[0].add(buckets[1]).add(buckets[2]).add(buckets[3]).add(buckets[4]);
            Invoice any = entry.getValue().get(0);
            return new Row(entry.getKey(), any.getResident().getFullName(), any.getResident().getFlatNo(),
                    entry.getValue().size(), total, buckets[0], buckets[1], buckets[2], buckets[3], buckets[4], oldest);
        }).sorted(Comparator.comparing(Row::outstanding).reversed()).toList();

        BigDecimal outstanding = rows.stream().map(Row::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal notYetDue = rows.stream().map(Row::notYetDue).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Report(outstanding, outstanding.subtract(notYetDue), rows);
    }
}
