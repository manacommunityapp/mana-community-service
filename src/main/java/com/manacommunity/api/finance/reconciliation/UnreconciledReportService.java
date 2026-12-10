package com.manacommunity.api.finance.reconciliation;

import com.manacommunity.api.finance.entity.BrsLine;
import com.manacommunity.api.finance.entity.BrsSession;
import com.manacommunity.api.finance.entity.ChequePaymentRecord;
import com.manacommunity.api.finance.entity.PaymentGatewaySettlement;
import com.manacommunity.api.finance.office.CashCount;
import com.manacommunity.api.finance.office.CashCountRepository;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.finance.office.OfflinePaymentClaim;
import com.manacommunity.api.finance.office.OfflinePaymentClaimRepository;
import com.manacommunity.api.finance.repository.BrsLineRepository;
import com.manacommunity.api.finance.repository.BrsSessionRepository;
import com.manacommunity.api.finance.repository.ChequePaymentRecordRepository;
import com.manacommunity.api.finance.repository.PaymentGatewaySettlementRepository;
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
import java.util.Objects;
import java.util.Set;

/** Everything the finance office still has to match up, in one list, oldest first. */
@Service
@RequiredArgsConstructor
public class UnreconciledReportService {

    static final int MOST_ITEMS = 200;
    private static final Set<String> OPEN_BANK_LINES = Set.of("UNMATCHED", "SUSPENSE");
    private static final Set<String> OPEN_CHEQUES = Set.of("IN_HAND", "DEPOSITED");

    private final BrsSessionRepository bankSessions;
    private final BrsLineRepository bankLines;
    private final ChequePaymentRecordRepository cheques;
    private final PaymentGatewaySettlementRepository settlements;
    private final OfflinePaymentClaimRepository claims;
    private final CashCountRepository cashCounts;

    /** An amount is positive for money coming in and negative for money going out. */
    public record Item(LocalDate date, String description, String reference, BigDecimal amount, long daysOld) {
    }

    /** {@code count} and {@code total} cover everything; {@code items} holds at most the 200 oldest. */
    public record Group(String key, String title, String whatToDo, int count, BigDecimal total, List<Item> items) {
    }

    public record Report(LocalDate asOf, int count, List<Group> groups) {
    }

    @Transactional(readOnly = true)
    public Report report(AppUser office, LocalDate today) {
        Long communityId = FinanceOffice.require(office);
        List<Group> groups = List.of(
                group("BANK_LINES", "Bank statement lines not matched",
                        "Match each line to a bill or payment on the bank statement screen.",
                        unmatchedBankLines(communityId, today)),
                group("CHEQUES", "Cheques not yet cleared",
                        "Mark each cheque cleared or bounced once the bank has acted.",
                        openCheques(communityId, today)),
                group("SETTLEMENTS", "Payment gateway settlements not reconciled",
                        "Check each against the bank credit and mark it reconciled.",
                        pendingSettlements(communityId, today)),
                group("OFFLINE_PAYMENTS", "Offline payments waiting to be checked",
                        "Confirm or reject each payment a resident says they made.",
                        pendingClaims(communityId, today)),
                group("CASH_COUNT", "Cash does not agree with the books",
                        "Find the difference, correct the books, then count again.",
                        cashDifference(communityId, today)));
        List<Group> open = groups.stream().filter(g -> g.count() > 0).toList();
        return new Report(today, open.stream().mapToInt(Group::count).sum(), open);
    }

    private List<Item> unmatchedBankLines(Long communityId, LocalDate today) {
        List<Item> items = new ArrayList<>();
        for (BrsSession session : bankSessions.findByCommunityIdOrderByCreatedAtDesc(communityId)) {
            for (BrsLine line : bankLines.findBySessionIdOrderByValueDateAsc(session.getId())) {
                if (OPEN_BANK_LINES.contains(line.getMatchStatus())) {
                    BigDecimal amount = value(line.getCreditAmount()).subtract(value(line.getDebitAmount()));
                    items.add(item(line.getValueDate(), line.getDescription(), line.getUtrReference(), amount, today));
                }
            }
        }
        return items;
    }

    private List<Item> openCheques(Long communityId, LocalDate today) {
        return cheques.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                .filter(c -> OPEN_CHEQUES.contains(c.getStatus()))
                .map(c -> item(c.getDepositedDate() != null ? c.getDepositedDate() : c.getChequeDate(),
                        (c.getFlatNo() == null ? "Cheque" : "Flat " + c.getFlatNo())
                                + ("DEPOSITED".equals(c.getStatus()) ? ", deposited" : ", not yet deposited")
                                + (c.getBankName() == null ? "" : ", " + c.getBankName()),
                        c.getChequeNumber(), value(c.getAmount()), today))
                .toList();
    }

    private List<Item> pendingSettlements(Long communityId, LocalDate today) {
        return settlements.findByCommunityIdAndStatusOrderBySettlementDateDesc(communityId, "PENDING").stream()
                .map((PaymentGatewaySettlement s) -> item(s.getSettlementDate(), "Gateway settlement",
                        s.getUtrNumber(), value(s.getNetAmount()), today))
                .toList();
    }

    private List<Item> pendingClaims(Long communityId, LocalDate today) {
        return claims.findByCommunityIdAndStatusOrderByCreatedAtAsc(communityId, OfflinePaymentClaim.Status.PENDING)
                .stream()
                .map(c -> item(c.getPaidOn(),
                        "Flat " + Objects.toString(c.getFlatNumber(), "?") + ", " + c.getMode(),
                        c.getReferenceNo(), value(c.getAmount()), today))
                .toList();
    }

    /** Only the latest count matters: an earlier difference was either fixed or shows up again. */
    private List<Item> cashDifference(Long communityId, LocalDate today) {
        return cashCounts.findTop30ByCommunityIdOrderByCountedAtDesc(communityId).stream()
                .limit(1)
                .filter(c -> value(c.getDifference()).signum() != 0)
                .map((CashCount c) -> item(c.getCountedAt().toLocalDate(),
                        c.getNote() == null ? "Last cash count" : c.getNote(), null, c.getDifference(), today))
                .toList();
    }

    private static Group group(String key, String title, String whatToDo, List<Item> items) {
        BigDecimal total = items.stream().map(Item::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Item> oldestFirst = items.stream()
                .sorted(Comparator.comparingLong(Item::daysOld).reversed())
                .limit(MOST_ITEMS)
                .toList();
        return new Group(key, title, whatToDo, items.size(), total, oldestFirst);
    }

    private static Item item(LocalDate date, String description, String reference, BigDecimal amount, LocalDate today) {
        long age = date == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(date, today));
        return new Item(date, description, reference, amount, age);
    }

    private static BigDecimal value(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
