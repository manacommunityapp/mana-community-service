package com.manacommunity.api.finance.posting;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.finance.office.FixedDeposit;
import com.manacommunity.api.finance.office.PettyCashEntry;
import com.manacommunity.api.finance.office.SocietyDeposit;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Posts the cash box, flat deposit and fixed deposit registers to the society's accounts.
 *
 * <p>Off until the office chooses the accounts. Each posting happens in the same transaction as the
 * record it comes from, so a record that cannot be posted (for example into a closed period) is not
 * saved. Something that was posted is always followed up in the accounts (void, refund, closure),
 * even if posting has been switched off since.</p>
 */
@Service
@RequiredArgsConstructor
public class RegisterPostingService {

    static final String CASH = "PETTY_CASH";
    static final String CASH_VOID = "PETTY_CASH_VOID";
    static final String DEPOSIT = "FLAT_DEPOSIT";
    static final String DEPOSIT_REFUND = "FLAT_DEPOSIT_REFUND";
    static final String FD = "FIXED_DEPOSIT";
    static final String FD_CLOSE = "FIXED_DEPOSIT_CLOSE";

    private final PostingAccountsRepository settings;
    private final AccountRepository accounts;
    private final JournalEntryRepository journal;
    private final AccountingEngine engine;

    public record Choice(String code, String name, String type) {
    }

    public record View(PostingAccounts settings, List<Choice> accounts) {
    }

    public record Input(boolean enabled, String bankCode, String pettyCashCode, String pettyExpenseCode,
                        String depositsHeldCode, String depositIncomeCode, String fixedDepositCode,
                        String interestIncomeCode) {
    }

    @Transactional(readOnly = true)
    public View view(AppUser office) {
        Long communityId = FinanceOffice.require(office);
        List<Choice> choices = accounts.findByIsActiveTrue().stream()
                .filter(a -> a.getCommunityId() == null || communityId.equals(a.getCommunityId()))
                .map(a -> new Choice(a.getCode(), a.getName(), a.getAccountType().name()))
                .sorted(Comparator.comparing(Choice::code))
                .toList();
        PostingAccounts current = settings.findById(communityId)
                .orElseGet(() -> PostingAccounts.builder().communityId(communityId).build());
        return new View(current, choices);
    }

    @Transactional
    public PostingAccounts save(AppUser office, Input in, LocalDate today) {
        Long communityId = FinanceOffice.require(office);
        PostingAccounts row = settings.findById(communityId)
                .orElseGet(() -> PostingAccounts.builder().communityId(communityId).build());
        row.setBankCode(check(communityId, in.bankCode(), AccountType.ASSET, "bank account", in.enabled()));
        row.setPettyCashCode(check(communityId, in.pettyCashCode(), AccountType.ASSET, "cash box account", in.enabled()));
        row.setPettyExpenseCode(check(communityId, in.pettyExpenseCode(), AccountType.EXPENSE, "cash box expense account", in.enabled()));
        row.setDepositsHeldCode(check(communityId, in.depositsHeldCode(), AccountType.LIABILITY, "deposits held account", in.enabled()));
        row.setDepositIncomeCode(check(communityId, in.depositIncomeCode(), AccountType.INCOME, "income account for money kept from deposits", in.enabled()));
        row.setFixedDepositCode(check(communityId, in.fixedDepositCode(), AccountType.ASSET, "fixed deposits account", in.enabled()));
        row.setInterestIncomeCode(check(communityId, in.interestIncomeCode(), AccountType.INCOME, "interest income account", in.enabled()));
        if (in.enabled()) {
            if (row.getBankCode().equals(row.getPettyCashCode()) || row.getBankCode().equals(row.getFixedDepositCode())
                    || row.getPettyCashCode().equals(row.getFixedDepositCode())) {
                throw new InvalidInputException("The bank, the cash box and the fixed deposits need three different accounts.");
            }
            if (!row.isEnabled() || row.getPostsFrom() == null) {
                row.setPostsFrom(today);
            }
        }
        row.setEnabled(in.enabled());
        row.setUpdatedBy(office.getFullName());
        row.setUpdatedAt(LocalDateTime.now());
        return settings.save(row);
    }

    // ── Cash box ───────────────────────────────────────────────────────────

    @Transactional
    public void cashRecorded(PettyCashEntry entry) {
        activeFor(entry.getCommunityId(), entry.getEntryDate()).ifPresent(a -> {
            boolean cashIn = entry.getKind() == PettyCashEntry.Kind.RECEIPT;
            String text = (cashIn ? "Cash put in the cash box: " : "Cash box payment: ") + entry.getDescription();
            post(entry.getCommunityId(), CASH, entry.getId(), entry.getEntryDate(), text, List.of(
                    debit(cashIn ? a.getPettyCashCode() : a.getPettyExpenseCode(), entry.getAmount(), text),
                    credit(cashIn ? a.getBankCode() : a.getPettyCashCode(), entry.getAmount(), text)));
        });
    }

    /** Books the opposite of what was posted for a cash box entry that has been voided. */
    @Transactional
    public void cashVoided(PettyCashEntry entry, LocalDate today) {
        posted(CASH, entry.getId()).ifPresent(original -> {
            String text = "Voided cash box entry " + original.getEntryNumber() + ": " + entry.getVoidReason();
            post(entry.getCommunityId(), CASH_VOID, entry.getId(), today, text, original.getLines().stream()
                    .map(l -> line(l.getAccount().getCode(), l.getCreditAmount(), l.getDebitAmount(), text))
                    .toList());
        });
    }

    // ── Flat deposits ──────────────────────────────────────────────────────

    @Transactional
    public void depositReceived(SocietyDeposit deposit) {
        activeFor(deposit.getCommunityId(), deposit.getReceivedOn()).ifPresent(a -> {
            String text = "Deposit from flat " + deposit.getFlatNumber();
            post(deposit.getCommunityId(), DEPOSIT, deposit.getId(), deposit.getReceivedOn(), text, List.of(
                    debit(a.getBankCode(), deposit.getAmount(), text),
                    credit(a.getDepositsHeldCode(), deposit.getAmount(), text)));
        });
    }

    @Transactional
    public void depositRefunded(SocietyDeposit deposit) {
        if (posted(DEPOSIT, deposit.getId()).isEmpty()) {
            return;
        }
        PostingAccounts a = chosen(deposit.getCommunityId());
        String text = "Deposit returned to flat " + deposit.getFlatNumber();
        List<JournalEntryRequest.LineRequest> lines = new ArrayList<>();
        lines.add(debit(a.getDepositsHeldCode(), deposit.getAmount(), text));
        if (deposit.getRefundedAmount().signum() > 0) {
            lines.add(credit(a.getBankCode(), deposit.getRefundedAmount(), text));
        }
        if (deposit.getDeductions().signum() > 0) {
            lines.add(credit(a.getDepositIncomeCode(), deposit.getDeductions(), "Kept from the deposit of flat " + deposit.getFlatNumber()));
        }
        post(deposit.getCommunityId(), DEPOSIT_REFUND, deposit.getId(), deposit.getRefundedOn(), text, lines);
    }

    // ── Fixed deposits ─────────────────────────────────────────────────────

    @Transactional
    public void fixedDepositOpened(FixedDeposit deposit) {
        activeFor(deposit.getCommunityId(), deposit.getStartDate()).ifPresent(a -> {
            String text = "Fixed deposit with " + deposit.getBankName();
            post(deposit.getCommunityId(), FD, deposit.getId(), deposit.getStartDate(), text, List.of(
                    debit(a.getFixedDepositCode(), deposit.getPrincipal(), text),
                    credit(a.getBankCode(), deposit.getPrincipal(), text)));
        });
    }

    /** The difference between what the bank paid and what was put in is interest, or a loss against it. */
    @Transactional
    public void fixedDepositClosed(FixedDeposit deposit) {
        if (posted(FD, deposit.getId()).isEmpty()) {
            return;
        }
        PostingAccounts a = chosen(deposit.getCommunityId());
        String text = "Fixed deposit with " + deposit.getBankName() + " closed";
        BigDecimal received = deposit.getClosedAmount();
        BigDecimal interest = received.subtract(deposit.getPrincipal());
        List<JournalEntryRequest.LineRequest> lines = new ArrayList<>();
        if (received.signum() > 0) {
            lines.add(debit(a.getBankCode(), received, text));
        }
        lines.add(credit(a.getFixedDepositCode(), deposit.getPrincipal(), text));
        if (interest.signum() > 0) {
            lines.add(credit(a.getInterestIncomeCode(), interest, text));
        } else if (interest.signum() < 0) {
            lines.add(debit(a.getInterestIncomeCode(), interest.negate(), text));
        }
        post(deposit.getCommunityId(), FD_CLOSE, deposit.getId(), deposit.getClosedOn(), text, lines);
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private Optional<PostingAccounts> activeFor(Long communityId, LocalDate date) {
        return settings.findById(communityId)
                .filter(PostingAccounts::isEnabled)
                .filter(a -> a.getPostsFrom() == null || !date.isBefore(a.getPostsFrom()));
    }

    private PostingAccounts chosen(Long communityId) {
        return settings.findById(communityId)
                .orElseThrow(() -> new InvalidInputException("Choose the accounts to post to first."));
    }

    private Optional<JournalEntry> posted(String type, Long id) {
        return journal.findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(SourceModule.TREASURY, type, id);
    }

    private void post(Long communityId, String type, Long id, LocalDate date, String narration,
                      List<JournalEntryRequest.LineRequest> lines) {
        engine.createAndPostJournalEntry(JournalEntryRequest.builder()
                .communityId(communityId).entryDate(date).narration(narration)
                .sourceModule(SourceModule.TREASURY).sourceDocumentType(type).sourceDocumentId(id)
                .lines(lines)
                .build());
    }

    private String check(Long communityId, String code, AccountType type, String what, boolean required) {
        if (code == null || code.isBlank()) {
            if (required) {
                throw new InvalidInputException("Choose the " + what + ".");
            }
            return null;
        }
        String wanted = code.trim();
        Account account = accounts.findByCommunityIdAndCode(communityId, wanted)
                .or(() -> accounts.findByCode(wanted).filter(a -> a.getCommunityId() == null))
                .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                .orElseThrow(() -> new InvalidInputException("No account with the code " + wanted + "."));
        if (account.getAccountType() != type) {
            throw new InvalidInputException("The " + what + " must be an " + type.name().toLowerCase() + " account.");
        }
        return account.getCode();
    }

    private static JournalEntryRequest.LineRequest debit(String code, BigDecimal amount, String narration) {
        return line(code, amount, BigDecimal.ZERO, narration);
    }

    private static JournalEntryRequest.LineRequest credit(String code, BigDecimal amount, String narration) {
        return line(code, BigDecimal.ZERO, amount, narration);
    }

    private static JournalEntryRequest.LineRequest line(String code, BigDecimal debit, BigDecimal credit, String narration) {
        return JournalEntryRequest.LineRequest.builder()
                .accountCode(code).debitAmount(debit).creditAmount(credit).narration(narration).build();
    }
}
