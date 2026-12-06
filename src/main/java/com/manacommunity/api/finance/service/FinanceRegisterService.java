package com.manacommunity.api.finance.service;

import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Registers read straight from the books: the day book, maintenance collections and member advances. */
@Service
@RequiredArgsConstructor
public class FinanceRegisterService {

    private static final int LONGEST_RANGE_DAYS = 731;

    private final GeneralLedgerEntryRepository ledger;
    private final InvoiceRepository invoices;
    private final PaymentOrderRepository payments;
    private final CommunityResidentWalletRepository wallets;
    private final AppUserRepository users;

    public record DayBookRow(LocalDate date, String voucherNumber, String accountCode, String accountName,
                             String description, BigDecimal debit, BigDecimal credit) {
    }

    public record DayBook(LocalDate from, LocalDate to, BigDecimal totalDebit, BigDecimal totalCredit,
                          List<DayBookRow> entries) {
    }

    public record Receipt(LocalDate date, String flatNumber, String residentName, String invoiceNumber,
                          String method, BigDecimal amount) {
    }

    public record Collections(LocalDate from, LocalDate to, BigDecimal total, List<Receipt> receipts) {
    }

    public record Advance(Long residentId, String residentName, String flatNumber, BigDecimal balance) {
    }

    public record Advances(BigDecimal total, List<Advance> accounts) {
    }

    @Transactional(readOnly = true)
    public DayBook dayBook(Long communityId, LocalDate from, LocalDate to) {
        Range range = Range.of(from, to);
        List<DayBookRow> rows = ledger.findByCommunityIdOrderByEntryDateDesc(communityId).stream()
                .filter(e -> range.holds(e.getEntryDate()))
                .sorted(Comparator.comparing(GeneralLedgerEntry::getEntryDate)
                        .thenComparing(e -> e.getId() == null ? 0L : e.getId()))
                .map(e -> new DayBookRow(e.getEntryDate(), e.getVoucherNumber(), e.getAccountCode(), e.getAccountName(),
                        e.getDescription(), orZero(e.getDebit()), orZero(e.getCredit())))
                .toList();
        return new DayBook(range.from, range.to,
                rows.stream().map(DayBookRow::debit).reduce(BigDecimal.ZERO, BigDecimal::add),
                rows.stream().map(DayBookRow::credit).reduce(BigDecimal.ZERO, BigDecimal::add), rows);
    }

    /** Maintenance money received: each ledger payment, plus invoices settled in full without one. */
    @Transactional(readOnly = true)
    public Collections collections(Long communityId, LocalDate from, LocalDate to) {
        Range range = Range.of(from, to);
        List<Invoice> all = invoices.findByCommunityId(communityId);
        Map<Long, Invoice> byId = all.stream().collect(Collectors.toMap(Invoice::getId, Function.identity()));
        List<Receipt> receipts = new ArrayList<>();
        java.util.Set<Long> inLedger = new java.util.HashSet<>();
        for (PaymentOrder p : payments.findByCommunityIdAndReferenceType(communityId, PaymentReferenceType.MAINTENANCE_BILL)) {
            if (p.getStatus() != PaymentOrderStatus.SUCCESS && p.getStatus() != PaymentOrderStatus.PARTIALLY_REFUNDED) {
                continue;
            }
            inLedger.add(p.getReferenceId());
            var at = p.getUpdatedAt() != null ? p.getUpdatedAt() : p.getCreatedAt();
            Invoice invoice = byId.get(p.getReferenceId());
            if (invoice != null && at != null && range.holds(at.toLocalDate())) {
                receipts.add(receipt(at.toLocalDate(), invoice, p.getGateway().name(),
                        p.getAmount().subtract(orZero(p.getRefundedAmount()))));
            }
        }
        for (Invoice invoice : all) {
            if ("PAID".equalsIgnoreCase(invoice.getStatus()) && !inLedger.contains(invoice.getId())
                    && invoice.getPaidAt() != null && range.holds(invoice.getPaidAt().toLocalDate())) {
                receipts.add(receipt(invoice.getPaidAt().toLocalDate(), invoice, "RECORDED", orZero(invoice.getTotalAmount())));
            }
        }
        receipts.sort(Comparator.comparing(Receipt::date).thenComparing(r -> String.valueOf(r.invoiceNumber())));
        return new Collections(range.from, range.to,
                receipts.stream().map(Receipt::amount).reduce(BigDecimal.ZERO, BigDecimal::add), receipts);
    }

    @Transactional(readOnly = true)
    public Advances advances(Long communityId) {
        var held = wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(communityId, BigDecimal.ZERO);
        Map<Long, AppUser> members = users.findAllById(held.stream().map(w -> w.getResidentId()).toList()).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        List<Advance> accounts = held.stream().map(w -> {
            AppUser member = members.get(w.getResidentId());
            return new Advance(w.getResidentId(), member == null ? null : member.getFullName(),
                    member == null ? null : member.getFlatNo(), w.getBalance());
        }).toList();
        return new Advances(accounts.stream().map(Advance::balance).reduce(BigDecimal.ZERO, BigDecimal::add), accounts);
    }

    private static Receipt receipt(LocalDate date, Invoice invoice, String method, BigDecimal amount) {
        AppUser resident = invoice.getResident();
        return new Receipt(date, resident == null ? null : resident.getFlatNo(),
                resident == null ? null : resident.getFullName(), invoice.getInvoiceNumber(), method, amount);
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private record Range(LocalDate from, LocalDate to) {
        static Range of(LocalDate from, LocalDate to) {
            LocalDate end = to != null ? to : LocalDate.now();
            LocalDate start = from != null ? from : end.withDayOfMonth(1);
            if (start.isAfter(end) || start.plusDays(LONGEST_RANGE_DAYS).isBefore(end)) {
                throw new InvalidInputException("Choose a date range of up to two years, start before end.");
            }
            return new Range(start, end);
        }

        boolean holds(LocalDate date) {
            return date != null && !date.isBefore(from) && !date.isAfter(to);
        }
    }
}
