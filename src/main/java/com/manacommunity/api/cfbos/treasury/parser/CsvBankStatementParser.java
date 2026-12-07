package com.manacommunity.api.cfbos.treasury.parser;

import com.manacommunity.api.cfbos.treasury.entity.BankStatementTransaction;
import com.manacommunity.api.cfbos.treasury.enums.ReconciliationStatus;
import com.manacommunity.api.cfbos.treasury.enums.StatementType;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a bank's CSV statement by the columns the office points at, since every bank orders them differently.
 * Money may come as separate debit and credit columns, or as one signed amount column.
 */
@Component
public class CsvBankStatementParser {

    /** Which header names hold what. Debit and credit, or amount, must be given. */
    public record Mapping(String dateColumn, String descriptionColumn, String referenceColumn,
                          String debitColumn, String creditColumn, String amountColumn, String dateFormat) {
    }

    public record Preview(List<String> headers, List<List<String>> sample) {
    }

    private static final List<String> DATE_FORMATS = List.of("dd/MM/yyyy", "dd-MM-yyyy", "yyyy-MM-dd", "dd MMM yyyy", "dd-MMM-yyyy",
            "dd/MM/yy", "dd-MM-yy", "d/M/yyyy", "d-M-yyyy", "MM/dd/yyyy");
    private static final Pattern FLAT = Pattern.compile("(?i)\\b([A-Z]\\d?[-/ ]?\\d{2,4})\\b");
    private static final Pattern UTR = Pattern.compile("\\b(\\d{12}|[A-Z]{4}\\d{12,16})\\b");

    /** The header row and the first few rows, so the office can say which column is which. */
    public Preview preview(String csv) {
        List<List<String>> rows = rows(csv);
        if (rows.isEmpty()) {
            throw new InvalidInputException("That file is empty.");
        }
        int header = headerIndex(rows);
        return new Preview(rows.get(header), rows.subList(header + 1, Math.min(rows.size(), header + 6)));
    }

    public List<BankStatementTransaction> parse(String csv, Mapping mapping, Community community) {
        if (mapping == null || blank(mapping.dateColumn()) || (blank(mapping.amountColumn()) && blank(mapping.debitColumn()) && blank(mapping.creditColumn()))) {
            throw new InvalidInputException("Say which columns hold the date and the money.");
        }
        List<List<String>> rows = rows(csv);
        if (rows.isEmpty()) {
            throw new InvalidInputException("That file is empty.");
        }
        int headerRow = headerIndex(rows);
        List<String> headers = rows.get(headerRow);
        int date = index(headers, mapping.dateColumn(), true);
        int description = index(headers, mapping.descriptionColumn(), false);
        int reference = index(headers, mapping.referenceColumn(), false);
        int debit = index(headers, mapping.debitColumn(), false);
        int credit = index(headers, mapping.creditColumn(), false);
        int amount = index(headers, mapping.amountColumn(), false);
        if (amount < 0 && debit < 0 && credit < 0) {
            throw new InvalidInputException("Say which columns hold the money.");
        }

        List<BankStatementTransaction> out = new ArrayList<>();
        for (int i = headerRow + 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            String when = cell(row, date);
            if (when.isBlank()) continue;
            LocalDate day = date(when, mapping.dateFormat(), i + 1);
            BigDecimal credited = money(cell(row, credit));
            BigDecimal debited = money(cell(row, debit));
            if (amount >= 0) {
                BigDecimal signed = money(cell(row, amount));
                String raw = cell(row, amount).toUpperCase(Locale.ROOT);
                boolean negative = signed.signum() < 0 || raw.endsWith("DR") || raw.startsWith("-");
                if (negative) debited = signed.abs(); else credited = signed;
            }
            boolean isCredit = credited.signum() > 0;
            BigDecimal value = isCredit ? credited : debited;
            if (value.signum() <= 0) continue;

            String narration = cell(row, description);
            String ref = cell(row, reference);
            if (ref.isBlank()) {
                Matcher utr = UTR.matcher(narration);
                if (utr.find()) ref = utr.group(1);
            }
            BankStatementTransaction tx = new BankStatementTransaction();
            tx.setCommunity(community);
            tx.setStatementType(StatementType.CSV_STANDARD);
            tx.setStatus(ReconciliationStatus.UNMATCHED);
            tx.setTransactionDate(day);
            tx.setValueDate(day);
            tx.setAmount(value);
            tx.setEntryType(isCredit ? "CR" : "DR");
            tx.setReferenceNumber(ref.isBlank() ? null : ref);
            tx.setNarration(narration.isBlank() ? null : narration);
            Matcher flat = FLAT.matcher(narration);
            if (flat.find()) tx.setDetectedFlatNumber(flat.group(1).toUpperCase(Locale.ROOT).replace(" ", ""));
            out.add(tx);
        }
        if (out.isEmpty()) {
            throw new InvalidInputException("No money rows were found. Check the columns you chose.");
        }
        return out;
    }

    static LocalDate date(String text, String format, int line) {
        String value = text.trim();
        List<String> tries = blank(format) ? DATE_FORMATS : List.of(format.trim());
        for (String pattern : tries) {
            try {
                return LocalDate.parse(value, DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH));
            } catch (DateTimeParseException | IllegalArgumentException ignored) {
                // try the next one
            }
        }
        throw new InvalidInputException("Line " + line + ": cannot read the date \"" + value + "\"" + (blank(format) ? "." : " as " + format + "."));
    }

    static BigDecimal money(String text) {
        if (text == null) return BigDecimal.ZERO;
        String cleaned = text.replaceAll("(?i)[₹,\\s]|rs\\.?|inr|cr|dr", "");
        if (cleaned.isEmpty() || cleaned.equals("-")) return BigDecimal.ZERO;
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            throw new InvalidInputException("Cannot read the amount \"" + text.trim() + "\".");
        }
    }

    /** The first row that looks like a header: some banks put the account details above it. */
    private static int headerIndex(List<List<String>> rows) {
        for (int i = 0; i < Math.min(rows.size(), 25); i++) {
            long filled = rows.get(i).stream().filter(c -> !c.isBlank()).count();
            if (filled >= 3 && rows.get(i).stream().anyMatch(c -> c.toLowerCase(Locale.ROOT).matches(".*(date|narration|description|particulars).*"))) {
                return i;
            }
        }
        return 0;
    }

    private static int index(List<String> headers, String wanted, boolean required) {
        if (blank(wanted)) {
            if (required) throw new InvalidInputException("Say which column holds the date.");
            return -1;
        }
        for (int i = 0; i < headers.size(); i++) {
            if (headers.get(i).trim().equalsIgnoreCase(wanted.trim())) return i;
        }
        throw new InvalidInputException("The file has no column called \"" + wanted.trim() + "\".");
    }

    private static String cell(List<String> row, int index) {
        return index < 0 || index >= row.size() ? "" : row.get(index).trim();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /** Splits CSV text into rows of cells, honouring quotes and quoted commas. */
    static List<List<String>> rows(String csv) {
        String text = csv == null ? "" : csv.replace("\uFEFF", "");
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else if (ch == '"') quoted = false;
                else cell.append(ch);
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString());
                cell.setLength(0);
                if (row.stream().anyMatch(c -> !c.isBlank())) rows.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(ch);
            }
        }
        row.add(cell.toString());
        if (row.stream().anyMatch(c -> !c.isBlank())) rows.add(row);
        return rows;
    }
}
