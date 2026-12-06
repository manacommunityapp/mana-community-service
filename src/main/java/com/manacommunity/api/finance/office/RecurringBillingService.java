package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.BillingRun;
import com.manacommunity.api.service.IdempotentBillingService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * Bills the society on its own every month. A plan holds the charge sheet; on or after its billing day
 * each month the dues are generated once. The billing run itself is idempotent for a community, month
 * and reference, so a repeat or a restart can never bill the same month twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecurringBillingService {

    private final RecurringBillingPlanRepository plans;
    private final IdempotentBillingService billing;

    public record Input(String name, BigDecimal ratePerSqft, BigDecimal flatRate, BigDecimal sinkingFund,
                        BigDecimal waterCharges, BigDecimal parkingCharges, Boolean applyGst, Integer dueDays,
                        Integer billingDay, Boolean includeVacant, String tower, String occupancy, String reference) {
    }

    @Transactional(readOnly = true)
    public List<RecurringBillingPlan> list(AppUser office) {
        return plans.findByCommunityIdOrderByIdAsc(FinanceOffice.require(office));
    }

    @Transactional
    public RecurringBillingPlan add(AppUser office, Input in) {
        Long communityId = FinanceOffice.require(office);
        RecurringBillingPlan plan = RecurringBillingPlan.builder()
                .communityId(communityId).createdAt(LocalDateTime.now())
                .createdBy(office.getFullName()).build();
        apply(plan, in);
        assertNoClash(communityId, plan);
        return plans.save(plan);
    }

    @Transactional
    public RecurringBillingPlan update(AppUser office, Long id, Input in) {
        RecurringBillingPlan plan = owned(office, id);
        apply(plan, in);
        assertNoClash(plan.getCommunityId(), plan);
        return plans.save(plan);
    }

    @Transactional
    public RecurringBillingPlan setActive(AppUser office, Long id, boolean active) {
        RecurringBillingPlan plan = owned(office, id);
        plan.setActive(active);
        if (active) assertNoClash(plan.getCommunityId(), plan);
        return plans.save(plan);
    }

    /** Runs a plan for this month now, whatever day it is; billing the month twice is still impossible. */
    @Transactional
    public RecurringBillingPlan runNow(AppUser office, Long id, LocalDate today) {
        RecurringBillingPlan plan = owned(office, id);
        if (!plan.isActive()) {
            throw new InvalidInputException("Switch the plan on first.");
        }
        run(plan, today);
        return plans.save(plan);
    }

    @Scheduled(cron = "${app.finance.recurring-billing-cron:0 30 6 * * *}")
    public void runDue() {
        LocalDate today = LocalDate.now();
        for (RecurringBillingPlan plan : plans.findByActiveTrue()) {
            if (!isDue(plan, today)) continue;
            try {
                run(plan, today);
            } catch (RuntimeException e) {
                log.warn("Recurring billing plan {} for community {} could not run", plan.getId(), plan.getCommunityId(), e);
            }
            plans.save(plan);
        }
    }

    static boolean isDue(RecurringBillingPlan plan, LocalDate today) {
        return plan.isActive()
                && today.getDayOfMonth() >= plan.getBillingDay()
                && !YearMonth.from(today).toString().equals(plan.getLastRunPeriod());
    }

    private void run(RecurringBillingPlan plan, LocalDate today) {
        YearMonth period = YearMonth.from(today);
        String reference = blankToNull(plan.getReference());
        try {
            BillingRun result = billing.startOrResumeBillingRun(
                    plan.getCommunityId(), period.getMonthValue(), period.getYear(), reference,
                    new IdempotentBillingService.Charges(plan.getRatePerSqft(), plan.getFlatRate(), plan.getSinkingFund(),
                            plan.getWaterCharges(), plan.getParkingCharges(), plan.isApplyGst(), false, plan.getDueDays()),
                    new IdempotentBillingService.VacantFlats(plan.isIncludeVacant(), null),
                    new IdempotentBillingService.Target(blankToNull(plan.getTower()), blankToNull(plan.getOccupancy())));
            plan.setLastRunAt(LocalDateTime.now());
            if (result.getFailedFlats() > 0) {
                plan.setLastRunNote(period + ": billed " + result.getProcessedFlats() + " flats, "
                        + result.getFailedFlats() + " failed; will try again");
            } else {
                plan.setLastRunPeriod(period.toString());
                plan.setLastRunNote(period + ": billed " + result.getProcessedFlats() + " flats");
            }
        } catch (RuntimeException e) {
            plan.setLastRunAt(LocalDateTime.now());
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            plan.setLastRunNote(period + ": not billed - " + (why.length() > 240 ? why.substring(0, 240) : why));
            throw e;
        }
    }

    private void apply(RecurringBillingPlan plan, Input in) {
        if (in.name() == null || in.name().isBlank()) {
            throw new InvalidInputException("Give the plan a name.");
        }
        plan.setName(in.name().trim());
        plan.setRatePerSqft(money(in.ratePerSqft()));
        plan.setFlatRate(money(in.flatRate()));
        plan.setSinkingFund(money(in.sinkingFund()));
        plan.setWaterCharges(money(in.waterCharges()));
        plan.setParkingCharges(money(in.parkingCharges()));
        if (plan.getRatePerSqft().signum() == 0 && plan.getFlatRate().signum() == 0 && plan.getSinkingFund().signum() == 0
                && plan.getWaterCharges().signum() == 0 && plan.getParkingCharges().signum() == 0) {
            throw new InvalidInputException("Set at least one charge above zero.");
        }
        plan.setApplyGst(in.applyGst() != null && in.applyGst());
        int due = in.dueDays() == null ? 15 : in.dueDays();
        if (due < 1 || due > 90) {
            throw new InvalidInputException("Bills fall due 1 to 90 days after they are raised.");
        }
        plan.setDueDays(due);
        int day = in.billingDay() == null ? 1 : in.billingDay();
        if (day < 1 || day > 28) {
            throw new InvalidInputException("Bills go out on a day from 1 to 28, so every month has it.");
        }
        plan.setBillingDay(day);
        plan.setIncludeVacant(in.includeVacant() != null && in.includeVacant());
        plan.setTower(blankToNull(in.tower()));
        String occupancy = blankToNull(in.occupancy());
        if (occupancy != null) {
            occupancy = occupancy.toUpperCase();
            if (!occupancy.equals("OWNER") && !occupancy.equals("TENANT")) {
                throw new InvalidInputException("Occupancy is OWNER or TENANT.");
            }
        }
        plan.setOccupancy(occupancy);
        plan.setReference(blankToNull(in.reference()));
        if ((plan.getTower() != null || plan.getOccupancy() != null) && plan.getReference() == null) {
            throw new InvalidInputException("A plan for one tower or one kind of resident needs a reference, such as 'Tower A'.");
        }
    }

    /** Two plans billing the same community, month and reference would collide in the billing run. */
    private void assertNoClash(Long communityId, RecurringBillingPlan plan) {
        for (RecurringBillingPlan other : plans.findByCommunityIdOrderByIdAsc(communityId)) {
            if (!other.isActive() || !plan.isActive() || (other.getId() != null && other.getId().equals(plan.getId()))) continue;
            if (Objects.equals(other.getReference(), plan.getReference())) {
                throw new InvalidInputException("Another active plan already bills with "
                        + (plan.getReference() == null ? "no reference" : "the reference '" + plan.getReference() + "'")
                        + ". Give this one a different reference.");
            }
        }
    }

    private RecurringBillingPlan owned(AppUser office, Long id) {
        Long communityId = FinanceOffice.require(office);
        return plans.findById(id).filter(p -> p.getCommunityId().equals(communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Billing plan", "id", String.valueOf(id)));
    }

    private static BigDecimal money(BigDecimal value) {
        if (value == null) return BigDecimal.ZERO;
        if (value.signum() < 0) {
            throw new InvalidInputException("Charges cannot be negative.");
        }
        return value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
