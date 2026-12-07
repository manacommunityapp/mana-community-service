package com.manacommunity.api.finance.office;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Two ways for the office to book money moving between accounts without writing a journal by hand:
 * a contra transfer between cash and bank accounts, and a bulk upload of simple two-account entries.
 */
@Service
@RequiredArgsConstructor
public class LedgerEntriesService {

    static final int MOST_ROWS = 500;
    private static final Pattern CASH_OR_BANK = Pattern.compile("cash|bank|petty", Pattern.CASE_INSENSITIVE);

    private final AccountRepository accounts;
    private final AccountingEngine engine;

    public record AccountView(String code, String name, boolean bank) {
    }

    public record Transfer(String fromCode, String toCode, BigDecimal amount, String date, String narration) {
    }

    public record Row(String date, String debitCode, String creditCode, BigDecimal amount, String narration) {
    }

    public record RowResult(int row, String error, String entryNumber) {
    }

    public record BulkResult(boolean committed, int rows, int failed, List<RowResult> results) {
    }

    /** Cash and bank accounts the society may move money between. */
    @Transactional(readOnly = true)
    public List<AccountView> cashAndBank(AppUser office) {
        Long communityId = FinanceOffice.require(office);
        return accounts.findByIsActiveTrue().stream()
                .filter(a -> mine(a, communityId) && cashOrBank(a))
                .map(a -> new AccountView(a.getCode(), a.getName(), Boolean.TRUE.equals(a.getIsBankAccount())))
                .sorted(java.util.Comparator.comparing(AccountView::code))
                .toList();
    }

    @Transactional
    public JournalEntry transfer(AppUser office, Transfer in, LocalDate today) {
        Long communityId = FinanceOffice.require(office);
        if (in.fromCode() == null || in.toCode() == null || in.fromCode().equalsIgnoreCase(in.toCode())) {
            throw new InvalidInputException("Choose two different accounts.");
        }
        if (in.amount() == null || in.amount().signum() <= 0) {
            throw new InvalidInputException("The amount must be more than zero.");
        }
        LocalDate date = date(in.date(), today);
        Account from = account(communityId, in.fromCode());
        Account to = account(communityId, in.toCode());
        if (!cashOrBank(from) || !cashOrBank(to)) {
            throw new InvalidInputException("A transfer is only between cash and bank accounts.");
        }
        String narration = in.narration() == null || in.narration().isBlank()
                ? "Transfer from " + from.getName() + " to " + to.getName() : in.narration().trim();
        return engine.createAndPostJournalEntry(JournalEntryRequest.builder()
                .communityId(communityId).entryDate(date).narration(narration)
                .sourceModule(SourceModule.TREASURY)
                .lines(List.of(line(to.getCode(), in.amount(), BigDecimal.ZERO, narration),
                        line(from.getCode(), BigDecimal.ZERO, in.amount(), narration)))
                .build());
    }

    /**
     * Books a list of two-account entries (debit one account, credit another). Every row is checked first.
     * With {@code commit} false nothing is booked, so the office can fix mistakes; with it true, either every row is
     * booked or none is.
     */
    @Transactional
    public BulkResult bulk(AppUser office, List<Row> rows, boolean commit, LocalDate today) {
        Long communityId = FinanceOffice.require(office);
        if (rows == null || rows.isEmpty()) {
            throw new InvalidInputException("There are no rows to upload.");
        }
        if (rows.size() > MOST_ROWS) {
            throw new InvalidInputException("Upload at most " + MOST_ROWS + " rows at a time.");
        }
        List<RowResult> results = new ArrayList<>();
        List<JournalEntryRequest> ready = new ArrayList<>();
        int failed = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            try {
                ready.add(request(communityId, row, today));
                results.add(new RowResult(i + 1, null, null));
            } catch (InvalidInputException e) {
                failed++;
                results.add(new RowResult(i + 1, e.getMessage(), null));
            }
        }
        if (failed > 0 || !commit) {
            return new BulkResult(false, rows.size(), failed, results);
        }
        List<RowResult> booked = new ArrayList<>();
        for (int i = 0; i < ready.size(); i++) {
            JournalEntry entry = engine.createAndPostJournalEntry(ready.get(i));
            booked.add(new RowResult(i + 1, null, entry.getEntryNumber()));
        }
        return new BulkResult(true, rows.size(), 0, booked);
    }

    private JournalEntryRequest request(Long communityId, Row row, LocalDate today) {
        if (row.debitCode() == null || row.creditCode() == null || row.debitCode().equalsIgnoreCase(row.creditCode())) {
            throw new InvalidInputException("Debit and credit must be two different accounts.");
        }
        if (row.amount() == null || row.amount().signum() <= 0) {
            throw new InvalidInputException("The amount must be more than zero.");
        }
        LocalDate date = date(row.date(), today);
        Account debit = account(communityId, row.debitCode());
        Account credit = account(communityId, row.creditCode());
        String narration = row.narration() == null || row.narration().isBlank()
                ? debit.getName() + " / " + credit.getName() : row.narration().trim();
        return JournalEntryRequest.builder()
                .communityId(communityId).entryDate(date).narration(narration)
                .sourceModule(SourceModule.MANUAL)
                .lines(List.of(line(debit.getCode(), row.amount(), BigDecimal.ZERO, narration),
                        line(credit.getCode(), BigDecimal.ZERO, row.amount(), narration)))
                .build();
    }

    private Account account(Long communityId, String code) {
        String wanted = code.trim();
        return accounts.findByCommunityIdAndCode(communityId, wanted)
                .or(() -> accounts.findByCode(wanted).filter(a -> a.getCommunityId() == null))
                .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                .orElseThrow(() -> new InvalidInputException("No account with the code " + wanted + "."));
    }

    private static boolean mine(Account a, Long communityId) {
        return a.getCommunityId() == null || communityId.equals(a.getCommunityId());
    }

    private static boolean cashOrBank(Account a) {
        return a.getAccountType() == AccountType.ASSET
                && (Boolean.TRUE.equals(a.getIsBankAccount()) || (a.getName() != null && CASH_OR_BANK.matcher(a.getName()).find()));
    }

    private static LocalDate date(String value, LocalDate today) {
        if (value == null || value.isBlank()) {
            return today;
        }
        try {
            LocalDate date = LocalDate.parse(value.trim());
            if (date.isAfter(today)) {
                throw new InvalidInputException("The date cannot be in the future.");
            }
            return date;
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Dates look like 2026-12-31.");
        }
    }

    private static JournalEntryRequest.LineRequest line(String code, BigDecimal debit, BigDecimal credit, String narration) {
        return JournalEntryRequest.LineRequest.builder().accountCode(code).debitAmount(debit).creditAmount(credit)
                .narration(narration).build();
    }
}
