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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/** The register of the society's fixed deposits, with what each is worth today and what falls due soon. */
@Service
@RequiredArgsConstructor
public class FixedDepositService {

    static final Map<String, Integer> PERIODS_PER_YEAR = Map.of("MONTHLY", 12, "QUARTERLY", 4, "HALF_YEARLY", 2, "YEARLY", 1);

    private final FixedDepositRepository deposits;

    /** Posts to the society's accounts when the office has switched that on. */
    @Autowired(required = false)
    private RegisterPostingService posting;

    public record Input(String bankName, String accountRef, BigDecimal principal, BigDecimal interestRate,
                        String startDate, String maturityDate, String compounding, String purpose,
                        Boolean autoRenew, String notes) {
    }

    public record View(FixedDeposit deposit, BigDecimal accruedInterest, BigDecimal maturityValue, long daysToMaturity) {
    }

    public record Summary(BigDecimal principal, BigDecimal accruedInterest, BigDecimal maturityValue, int active, List<View> deposits) {
    }

    @Transactional
    public FixedDeposit add(AppUser office, Input input) {
        Long communityId = FinanceOffice.require(office);
        if (input.bankName() == null || input.bankName().isBlank()) {
            throw new InvalidInputException("Give the bank's name.");
        }
        if (input.principal() == null || input.principal().signum() <= 0) {
            throw new InvalidInputException("The amount deposited must be more than zero.");
        }
        if (input.interestRate() == null || input.interestRate().signum() < 0 || input.interestRate().compareTo(new BigDecimal("30")) > 0) {
            throw new InvalidInputException("The interest rate must be between 0 and 30 percent a year.");
        }
        LocalDate start = date(input.startDate(), "start");
        LocalDate maturity = date(input.maturityDate(), "maturity");
        if (!maturity.isAfter(start)) {
            throw new InvalidInputException("The deposit must mature after it starts.");
        }
        String compounding = input.compounding() == null ? "QUARTERLY" : input.compounding().trim().toUpperCase();
        if (!compounding.equals("SIMPLE") && !PERIODS_PER_YEAR.containsKey(compounding)) {
            throw new InvalidInputException("Interest is SIMPLE, MONTHLY, QUARTERLY, HALF_YEARLY or YEARLY.");
        }
        String ref = input.accountRef() == null ? null : input.accountRef().trim();
        if (ref != null && ref.length() > 40) {
            throw new InvalidInputException("The account reference can be at most 40 characters.");
        }
        FixedDeposit saved = deposits.save(FixedDeposit.builder()
                .communityId(communityId).bankName(input.bankName().trim()).accountRef(ref == null || ref.isEmpty() ? null : ref)
                .principal(input.principal()).interestRate(input.interestRate()).startDate(start).maturityDate(maturity)
                .compounding(compounding).purpose(blank(input.purpose())).autoRenew(Boolean.TRUE.equals(input.autoRenew()))
                .status(FixedDeposit.Status.ACTIVE).notes(blank(input.notes())).createdBy(office.getFullName())
                .createdAt(LocalDateTime.now()).build());
        if (posting != null) {
            posting.fixedDepositOpened(saved);
        }
        return saved;
    }

    @Transactional
    public FixedDeposit close(AppUser office, Long id, String closedOn, BigDecimal received) {
        Long communityId = FinanceOffice.require(office);
        FixedDeposit deposit = deposits.findById(id).filter(d -> communityId.equals(d.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("FixedDeposit", id));
        if (deposit.getStatus() == FixedDeposit.Status.CLOSED) {
            throw new InvalidInputException("This deposit is already closed.");
        }
        if (received == null || received.signum() < 0) {
            throw new InvalidInputException("Give the amount received from the bank.");
        }
        deposit.setStatus(FixedDeposit.Status.CLOSED);
        deposit.setClosedOn(date(closedOn, "closing"));
        deposit.setClosedAmount(received);
        FixedDeposit closed = deposits.save(deposit);
        if (posting != null) {
            posting.fixedDepositClosed(closed);
        }
        return closed;
    }

    /** All deposits, those past maturity shown as MATURED, with value as of the given day. */
    @Transactional(readOnly = true)
    public Summary summary(AppUser office, LocalDate asOf) {
        Long communityId = FinanceOffice.require(office);
        List<View> views = deposits.findByCommunityIdOrderByMaturityDateAsc(communityId).stream()
                .map(d -> view(d, asOf)).toList();
        List<View> live = views.stream().filter(v -> v.deposit().getStatus() != FixedDeposit.Status.CLOSED).toList();
        return new Summary(
                live.stream().map(v -> v.deposit().getPrincipal()).reduce(BigDecimal.ZERO, BigDecimal::add),
                live.stream().map(View::accruedInterest).reduce(BigDecimal.ZERO, BigDecimal::add),
                live.stream().map(View::maturityValue).reduce(BigDecimal.ZERO, BigDecimal::add),
                (int) live.stream().filter(v -> v.deposit().getStatus() == FixedDeposit.Status.ACTIVE).count(), views);
    }

    static View view(FixedDeposit d, LocalDate asOf) {
        LocalDate upTo = asOf.isAfter(d.getMaturityDate()) ? d.getMaturityDate() : asOf;
        BigDecimal accrued = valueOn(d, upTo).subtract(d.getPrincipal());
        FixedDeposit shown = d;
        if (d.getStatus() == FixedDeposit.Status.ACTIVE && asOf.isAfter(d.getMaturityDate())) {
            shown = FixedDeposit.builder().id(d.getId()).communityId(d.getCommunityId()).bankName(d.getBankName())
                    .accountRef(d.getAccountRef()).principal(d.getPrincipal()).interestRate(d.getInterestRate())
                    .startDate(d.getStartDate()).maturityDate(d.getMaturityDate()).compounding(d.getCompounding())
                    .purpose(d.getPurpose()).autoRenew(d.isAutoRenew()).status(FixedDeposit.Status.MATURED)
                    .notes(d.getNotes()).createdBy(d.getCreatedBy()).createdAt(d.getCreatedAt()).version(d.getVersion()).build();
        }
        return new View(shown, accrued, valueOn(d, d.getMaturityDate()), ChronoUnit.DAYS.between(asOf, d.getMaturityDate()));
    }

    /** Principal plus interest to the given day: simple interest, or compounded each period as the bank does. */
    static BigDecimal valueOn(FixedDeposit d, LocalDate day) {
        long days = Math.max(0, ChronoUnit.DAYS.between(d.getStartDate(), day));
        double years = days / 365.0;
        double rate = d.getInterestRate().doubleValue() / 100.0;
        double principal = d.getPrincipal().doubleValue();
        Integer n = PERIODS_PER_YEAR.get(d.getCompounding());
        double value = n == null ? principal * (1 + rate * years) : principal * Math.pow(1 + rate / n, n * years);
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static LocalDate date(String value, String what) {
        try {
            return LocalDate.parse(value == null ? "" : value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidInputException("Give the " + what + " date as yyyy-mm-dd.");
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
