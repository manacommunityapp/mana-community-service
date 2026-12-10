package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import com.manacommunity.api.finance.posting.RegisterPostingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** The office's cash box: what went in, what small payments came out, and what is left. */
@Service
@RequiredArgsConstructor
public class PettyCashService {

    private final PettyCashEntryRepository entries;

    /** Posts to the society's accounts when the office has switched that on. */
    @Autowired(required = false)
    private RegisterPostingService posting;

    public record Input(String kind, BigDecimal amount, String entryDate, String category, String description,
                        String paidTo, String voucherNo) {
    }

    public record Row(PettyCashEntry entry, BigDecimal balance) {
    }

    public record Book(LocalDate from, LocalDate to, BigDecimal opening, BigDecimal receipts, BigDecimal payments,
                       BigDecimal closing, BigDecimal balanceNow, List<Row> rows) {
    }

    @Transactional
    public PettyCashEntry add(AppUser office, Input input, LocalDate today) {
        Long communityId = FinanceOffice.require(office);
        PettyCashEntry.Kind kind;
        try {
            kind = PettyCashEntry.Kind.valueOf(input.kind() == null ? "" : input.kind().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("An entry is either a RECEIPT (cash in) or a PAYMENT (cash out).");
        }
        BigDecimal amount = input.amount();
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException("Enter a positive amount in rupees and paise.");
        }
        if (input.description() == null || input.description().isBlank()) {
            throw new InvalidInputException("Say what the entry is for.");
        }
        LocalDate date = input.entryDate() == null || input.entryDate().isBlank() ? today : parse(input.entryDate());
        if (date.isAfter(today)) {
            throw new InvalidInputException("The date cannot be in the future.");
        }
        if (kind == PettyCashEntry.Kind.PAYMENT && balance(communityId).compareTo(amount) < 0) {
            throw new InvalidInputException("The cash box has only Rs " + balance(communityId).toPlainString()
                    + ". Record the cash put in first.");
        }
        PettyCashEntry saved = entries.save(PettyCashEntry.builder()
                .communityId(communityId).entryDate(date).kind(kind).amount(amount)
                .category(blank(input.category())).description(input.description().trim())
                .paidTo(blank(input.paidTo())).voucherNo(blank(input.voucherNo()))
                .status(PettyCashEntry.Status.ACTIVE).recordedBy(office.getFullName())
                .createdAt(LocalDateTime.now()).build());
        if (saved.getVoucherNo() == null) {
            saved.setVoucherNo("PC-" + saved.getId());
            saved = entries.save(saved);
        }
        if (posting != null) {
            posting.cashRecorded(saved);
        }
        return saved;
    }

    /** An entry cannot be deleted; it is voided with a reason, and never in a way that leaves the box in debit. */
    @Transactional
    public PettyCashEntry voidEntry(AppUser office, Long id, String reason) {
        Long communityId = FinanceOffice.require(office);
        if (reason == null || reason.isBlank()) {
            throw new InvalidInputException("Say why the entry is voided.");
        }
        PettyCashEntry entry = entries.findById(id).filter(e -> communityId.equals(e.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("PettyCashEntry", id));
        if (entry.getStatus() == PettyCashEntry.Status.VOID) {
            throw new InvalidInputException("This entry is already void.");
        }
        if (entry.getKind() == PettyCashEntry.Kind.RECEIPT && balance(communityId).compareTo(entry.getAmount()) < 0) {
            throw new InvalidInputException("Voiding this cash receipt would leave the box in debit. Void the payments made from it first.");
        }
        entry.setStatus(PettyCashEntry.Status.VOID);
        entry.setVoidedBy(office.getFullName());
        entry.setVoidReason(reason.trim());
        PettyCashEntry voided = entries.save(entry);
        if (posting != null) {
            posting.cashVoided(voided, LocalDate.now());
        }
        return voided;
    }

    @Transactional(readOnly = true)
    public Book book(AppUser office, LocalDate from, LocalDate to) {
        Long communityId = FinanceOffice.require(office);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.withDayOfMonth(1);
        if (start.isAfter(end) || start.plusDays(731).isBefore(end)) {
            throw new InvalidInputException("Choose a date range of up to two years, start before end.");
        }
        BigDecimal opening = BigDecimal.ZERO;
        for (PettyCashEntry e : entries.findByCommunityIdAndStatus(communityId, PettyCashEntry.Status.ACTIVE)) {
            if (e.getEntryDate().isBefore(start)) {
                opening = opening.add(signed(e));
            }
        }
        BigDecimal running = opening;
        BigDecimal receipts = BigDecimal.ZERO;
        BigDecimal payments = BigDecimal.ZERO;
        List<Row> rows = new ArrayList<>();
        for (PettyCashEntry e : entries.findByCommunityIdAndEntryDateBetweenOrderByEntryDateAscIdAsc(communityId, start, end)) {
            if (e.getStatus() == PettyCashEntry.Status.ACTIVE) {
                running = running.add(signed(e));
                if (e.getKind() == PettyCashEntry.Kind.RECEIPT) {
                    receipts = receipts.add(e.getAmount());
                } else {
                    payments = payments.add(e.getAmount());
                }
            }
            rows.add(new Row(e, running));
        }
        return new Book(start, end, opening, receipts, payments, running, balance(communityId), rows);
    }

    BigDecimal balance(Long communityId) {
        return entries.findByCommunityIdAndStatus(communityId, PettyCashEntry.Status.ACTIVE).stream()
                .map(PettyCashService::signed).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal signed(PettyCashEntry e) {
        return e.getKind() == PettyCashEntry.Kind.RECEIPT ? e.getAmount() : e.getAmount().negate();
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidInputException("Give the date as yyyy-mm-dd.");
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
