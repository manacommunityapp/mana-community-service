package com.manacommunity.api.finance.reports;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.entity.ChartOfAccount;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.ChartOfAccountRepository;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Where the society's cash and bank money came from and went to over a period, worked out from the ledger:
 * each voucher that moves cash is explained by its other lines.
 */
@Service
@RequiredArgsConstructor
public class CashFlowReportService {

    enum Kind {
        OPERATING("Day to day running"),
        INVESTING("Deposits and assets"),
        FINANCING("Funds and loans"),
        UNMATCHED("Not matched to an account");

        final String title;

        Kind(String title) {
            this.title = title;
        }
    }

    private final GeneralLedgerEntryRepository ledger;
    private final ChartOfAccountRepository accounts;

    /** An amount is positive for money in and negative for money out. */
    public record Line(String account, BigDecimal amount) {
    }

    public record Section(String name, BigDecimal total, List<Line> lines) {
    }

    public record Report(LocalDate from, LocalDate to, BigDecimal opening, BigDecimal netChange, BigDecimal closing,
                         List<Section> sections) {
    }

    @Transactional(readOnly = true)
    public Report report(Long communityId, LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.withDayOfMonth(1);
        if (start.isAfter(end)) {
            throw new InvalidInputException("The start date is after the end date.");
        }
        Map<String, ChartOfAccount> byCode = accounts.findByCommunityIdOrderByCode(communityId).stream()
                .filter(a -> a.getCode() != null)
                .collect(Collectors.toMap(ChartOfAccount::getCode, Function.identity(), (first, second) -> first));

        BigDecimal opening = BigDecimal.ZERO;
        Map<String, List<GeneralLedgerEntry>> vouchers = new LinkedHashMap<>();
        for (GeneralLedgerEntry entry : ledger.findByCommunityIdOrderByEntryDateDesc(communityId)) {
            LocalDate date = entry.getEntryDate();
            if (date == null || date.isAfter(end)) {
                continue;
            }
            if (date.isBefore(start)) {
                if (isCash(entry)) {
                    opening = opening.add(value(entry.getDebit())).subtract(value(entry.getCredit()));
                }
                continue;
            }
            // A line with no voucher number stands on its own.
            String voucher = entry.getVoucherNumber() == null || entry.getVoucherNumber().isBlank()
                    ? "line-" + entry.getId() + "-" + vouchers.size()
                    : entry.getVoucherNumber() + "@" + date;
            vouchers.computeIfAbsent(voucher, key -> new ArrayList<>()).add(entry);
        }

        Map<Kind, Map<String, BigDecimal>> flows = new EnumMap<>(Kind.class);
        BigDecimal netChange = BigDecimal.ZERO;
        for (List<GeneralLedgerEntry> lines : vouchers.values()) {
            if (lines.stream().noneMatch(CashFlowReportService::isCash)) {
                continue;
            }
            BigDecimal moved = BigDecimal.ZERO;
            BigDecimal explained = BigDecimal.ZERO;
            for (GeneralLedgerEntry line : lines) {
                if (isCash(line)) {
                    moved = moved.add(value(line.getDebit())).subtract(value(line.getCredit()));
                } else {
                    BigDecimal effect = value(line.getCredit()).subtract(value(line.getDebit()));
                    explained = explained.add(effect);
                    add(flows, kindOf(line, byCode.get(line.getAccountCode())), name(line), effect);
                }
            }
            netChange = netChange.add(moved);
            // Money moving between cash and bank nets to nothing; anything else left over is shown, not hidden.
            BigDecimal left = moved.subtract(explained);
            if (left.signum() != 0) {
                add(flows, Kind.UNMATCHED, "Entries with only one side recorded", left);
            }
        }

        List<Section> sections = new ArrayList<>();
        flows.forEach((kind, byAccount) -> {
            List<Line> lines = byAccount.entrySet().stream()
                    .filter(e -> e.getValue().signum() != 0)
                    .map(e -> new Line(e.getKey(), e.getValue()))
                    .toList();
            if (!lines.isEmpty()) {
                BigDecimal total = lines.stream().map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
                sections.add(new Section(kind.title, total, lines));
            }
        });
        return new Report(start, end, opening, netChange, opening.add(netChange), sections);
    }

    /** The same accounts the cash book and bank book show. A fixed deposit is money put away, not cash. */
    private static boolean isCash(GeneralLedgerEntry entry) {
        String code = entry.getAccountCode() == null ? "" : entry.getAccountCode();
        String name = entry.getAccountName() == null ? "" : entry.getAccountName().toUpperCase();
        if (name.contains("FIXED DEPOSIT")) {
            return false;
        }
        return List.of("1000", "1001", "1010", "1020").contains(code) || name.contains("CASH") || name.contains("BANK");
    }

    private static Kind kindOf(GeneralLedgerEntry line, ChartOfAccount account) {
        if (account == null || account.getType() == null) {
            return Kind.OPERATING;
        }
        String name = name(line).toUpperCase();
        return switch (account.getType()) {
            case INCOME, EXPENSE -> Kind.OPERATING;
            case ASSET -> name.contains("RECEIVABLE") ? Kind.OPERATING : Kind.INVESTING;
            case LIABILITY -> name.contains("LOAN") || name.contains("BORROW") ? Kind.FINANCING : Kind.OPERATING;
            case EQUITY_RESERVE -> Kind.FINANCING;
        };
    }

    private static void add(Map<Kind, Map<String, BigDecimal>> flows, Kind kind, String account, BigDecimal amount) {
        flows.computeIfAbsent(kind, k -> new TreeMap<>()).merge(account, amount, BigDecimal::add);
    }

    private static String name(GeneralLedgerEntry line) {
        if (line.getAccountName() != null && !line.getAccountName().isBlank()) {
            return line.getAccountName();
        }
        return line.getAccountCode() != null ? line.getAccountCode() : "Unnamed account";
    }

    private static BigDecimal value(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
