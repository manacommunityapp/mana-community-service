package com.manacommunity.api.finance.office;

import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

/** Counting the cash in hand and comparing it with the books, so a shortage shows up the day it happens. */
@Service
@RequiredArgsConstructor
public class CashCountService {

    private static final Pattern CASH = Pattern.compile("cash|petty", Pattern.CASE_INSENSITIVE);

    private final CashCountRepository counts;
    private final AccountRepository accounts;

    public record Overview(BigDecimal bookBalance, List<CashCount> counts) {
    }

    @Transactional(readOnly = true)
    public Overview overview(AppUser office) {
        Long communityId = FinanceOffice.require(office);
        return new Overview(bookBalance(communityId), counts.findTop30ByCommunityIdOrderByCountedAtDesc(communityId));
    }

    /** Records a count made now. The note is required when the cash does not match the books. */
    @Transactional
    public CashCount record(AppUser office, BigDecimal counted, String note, LocalDateTime now) {
        Long communityId = FinanceOffice.require(office);
        if (counted == null || counted.signum() < 0) {
            throw new InvalidInputException("Enter the cash counted, zero or more.");
        }
        BigDecimal book = bookBalance(communityId);
        BigDecimal difference = counted.subtract(book);
        if (difference.signum() != 0 && (note == null || note.isBlank())) {
            throw new InvalidInputException("The cash counted differs from the books by " + difference.abs().toPlainString()
                    + (difference.signum() < 0 ? " (short)" : " (extra)") + ". Say what you think the reason is.");
        }
        return counts.save(CashCount.builder().communityId(communityId).countedAt(now).counted(counted)
                .bookBalance(book).difference(difference)
                .note(note == null || note.isBlank() ? null : (note.trim().length() > 300 ? note.trim().substring(0, 300) : note.trim()))
                .countedBy(office.getFullName()).build());
    }

    /** What the books say is in the cash accounts (bank accounts are not counted). */
    BigDecimal bookBalance(Long communityId) {
        return accounts.findByIsActiveTrue().stream()
                .filter(a -> a.getAccountType() == AccountType.ASSET && !Boolean.TRUE.equals(a.getIsBankAccount())
                        && a.getName() != null && CASH.matcher(a.getName()).find()
                        && (a.getCommunityId() == null || communityId.equals(a.getCommunityId())))
                .map(Account::getCurrentBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
