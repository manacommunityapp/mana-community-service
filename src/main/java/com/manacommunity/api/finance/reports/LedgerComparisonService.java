package com.manacommunity.api.finance.reports;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.entity.ChartOfAccount;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.finance.repository.ChartOfAccountRepository;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The old ledger, which the statements are built from, beside the newer one that most of the app records
 * money in. It changes nothing: it is for checking what differs before the statements are moved over.
 *
 * <p>Accounts are matched by their code. An amount is what the account grew by in the period.</p>
 */
@Service
@RequiredArgsConstructor
public class LedgerComparisonService {

    private static final List<String> KINDS = List.of("Income", "Expense", "Asset", "Liability", "Equity", "Unknown");

    private final GeneralLedgerEntryRepository oldLedger;
    private final ChartOfAccountRepository oldAccounts;
    private final NewLedgerTotalsRepository newLedger;

    public record Account(String code, String name, BigDecimal oldAmount, BigDecimal newAmount, BigDecimal difference) {
    }

    public record Kind(String kind, BigDecimal oldTotal, BigDecimal newTotal, BigDecimal difference,
                       List<Account> accounts) {
    }

    /** {@code linesWithNoSociety} is only counted for a platform administrator, as it spans every society. */
    public record Report(LocalDate from, LocalDate to, long oldLines, long newLines, Long linesWithNoSociety,
                         List<Kind> kinds) {
    }

    /** One account as it builds up from both sides. */
    private static final class Running {
        private final String code;
        private String name;
        private String kind;
        private BigDecimal oldAmount = BigDecimal.ZERO;
        private BigDecimal newAmount = BigDecimal.ZERO;

        private Running(String code) {
            this.code = code;
        }
    }

    @Transactional(readOnly = true)
    public Report report(AppUser office, LocalDate from, LocalDate to) {
        Long communityId = FinanceOffice.require(office);
        LocalDate end = to != null ? to : LocalDate.now();
        // The financial year so far, which starts in April.
        LocalDate start = from != null ? from
                : LocalDate.of(end.getMonthValue() >= 4 ? end.getYear() : end.getYear() - 1, 4, 1);
        if (start.isAfter(end)) {
            throw new InvalidInputException("The start date is after the end date.");
        }
        Map<String, Running> accounts = new LinkedHashMap<>();

        Map<String, ChartOfAccount> chart = oldAccounts.findByCommunityIdOrderByCode(communityId).stream()
                .filter(a -> a.getCode() != null)
                .collect(Collectors.toMap(ChartOfAccount::getCode, Function.identity(), (first, second) -> first));
        long oldLines = 0;
        for (GeneralLedgerEntry line : oldLedger.findByCommunityIdOrderByEntryDateDesc(communityId)) {
            if (line.getEntryDate() == null || line.getEntryDate().isBefore(start) || line.getEntryDate().isAfter(end)) {
                continue;
            }
            oldLines++;
            String code = line.getAccountCode() != null ? line.getAccountCode() : "(no code)";
            Running account = accounts.computeIfAbsent(code, Running::new);
            ChartOfAccount known = chart.get(code);
            if (account.name == null) {
                account.name = line.getAccountName() != null ? line.getAccountName() : code;
            }
            if (account.kind == null && known != null && known.getType() != null) {
                account.kind = kind(known.getType().name());
            }
            account.oldAmount = account.oldAmount.add(grew(account.kind, line.getDebit(), line.getCredit()));
        }

        long newLines = 0;
        for (Object[] row : newLedger.totalsByAccount(communityId, start, end)) {
            Running account = accounts.computeIfAbsent((String) row[0], Running::new);
            if (account.name == null) {
                account.name = (String) row[1];
            }
            String kind = kind(String.valueOf(row[2]));
            if (account.kind == null) {
                account.kind = kind;
            }
            account.newAmount = account.newAmount.add(grew(kind, (BigDecimal) row[3], (BigDecimal) row[4]));
            newLines += ((Number) row[5]).longValue();
        }

        List<Kind> kinds = new ArrayList<>();
        for (String kind : KINDS) {
            List<Account> rows = accounts.values().stream()
                    .filter(a -> kind.equals(a.kind == null ? "Unknown" : a.kind))
                    .map(a -> new Account(a.code, a.name, a.oldAmount, a.newAmount, a.newAmount.subtract(a.oldAmount)))
                    .sorted(Comparator.comparing(Account::code))
                    .toList();
            if (!rows.isEmpty()) {
                BigDecimal oldTotal = rows.stream().map(Account::oldAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal newTotal = rows.stream().map(Account::newAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
                kinds.add(new Kind(kind, oldTotal, newTotal, newTotal.subtract(oldTotal), rows));
            }
        }
        Long untied = AccessRules.isPlatformAdmin(office) ? newLedger.linesWithNoSociety(start, end) : null;
        return new Report(start, end, oldLines, newLines, untied, kinds);
    }

    private static String kind(String type) {
        return switch (type) {
            case "INCOME" -> "Income";
            case "EXPENSE" -> "Expense";
            case "ASSET" -> "Asset";
            case "LIABILITY" -> "Liability";
            case "EQUITY", "EQUITY_RESERVE" -> "Equity";
            default -> "Unknown";
        };
    }

    /** Assets and expenses grow with debits; income, liabilities and equity grow with credits. */
    private static BigDecimal grew(String kind, BigDecimal debit, BigDecimal credit) {
        BigDecimal net = (debit == null ? BigDecimal.ZERO : debit).subtract(credit == null ? BigDecimal.ZERO : credit);
        return "Income".equals(kind) || "Liability".equals(kind) || "Equity".equals(kind) ? net.negate() : net;
    }
}
