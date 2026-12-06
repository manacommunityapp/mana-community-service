package com.manacommunity.api.finance.schedule;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.BillingRun;
import com.manacommunity.api.service.IdempotentBillingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Optional;

/**
 * Raises each society's monthly invoices on its chosen day. A run is keyed by society and month, so a
 * repeated or concurrent sweep, or an invoice run made by hand, cannot bill a month twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MaintenanceBillingScheduleService {

    private final MaintenanceBillingScheduleRepository schedules;
    private final IdempotentBillingService billing;

    public record Settings(Integer dayOfMonth, BigDecimal maintenancePerSqft, BigDecimal flatRate,
                           BigDecimal sinkingFund, BigDecimal waterCharges, BigDecimal parkingCharges,
                           Boolean applyGst, Integer dueDays, Boolean includeVacantFlats,
                           String vacantFlatsPayerEmail, Boolean enabled) {
    }

    public Optional<MaintenanceBillingSchedule> find(Long communityId) {
        return schedules.findByCommunityId(communityId);
    }

    /** Saves the schedule. If this month's billing day has already passed, it starts next month. */
    public MaintenanceBillingSchedule save(Long communityId, Long userId, Settings settings, LocalDate today) {
        int day = settings.dayOfMonth() == null ? 1 : settings.dayOfMonth();
        if (day < 1 || day > 28) {
            throw new InvalidInputException("Choose a billing day between 1 and 28.");
        }
        BigDecimal[] charges = {amount(settings.maintenancePerSqft()), amount(settings.flatRate()),
                amount(settings.sinkingFund()), amount(settings.waterCharges()), amount(settings.parkingCharges())};
        boolean enabled = settings.enabled() == null || settings.enabled();
        if (enabled && java.util.Arrays.stream(charges).allMatch(c -> c.signum() == 0)) {
            throw new InvalidInputException("At least one positive billing rate or charge head is required.");
        }
        MaintenanceBillingSchedule schedule = schedules.findByCommunityId(communityId)
                .orElseGet(() -> MaintenanceBillingSchedule.builder().communityId(communityId).build());
        schedule.setDayOfMonth(day);
        schedule.setMaintenancePerSqft(charges[0]);
        schedule.setFlatRate(charges[1]);
        schedule.setSinkingFund(charges[2]);
        schedule.setWaterCharges(charges[3]);
        schedule.setParkingCharges(charges[4]);
        schedule.setApplyGst(settings.applyGst() == null || settings.applyGst());
        schedule.setDueDays(settings.dueDays() == null || settings.dueDays() < 0 ? 15 : settings.dueDays());
        schedule.setIncludeVacantFlats(Boolean.TRUE.equals(settings.includeVacantFlats()));
        schedule.setVacantFlatsPayerEmail(settings.vacantFlatsPayerEmail());
        schedule.setEnabled(enabled);
        if (today.getDayOfMonth() >= day) {
            schedule.setLastBilledPeriod(YearMonth.from(today).toString());
        }
        schedule.setLastError(null);
        schedule.setUpdatedBy(userId);
        schedule.setUpdatedAt(LocalDateTime.now());
        return schedules.save(schedule);
    }

    @Scheduled(cron = "${app.finance.recurring-billing-cron:0 30 6 * * *}")
    public void runDueSchedules() {
        run(LocalDate.now());
    }

    void run(LocalDate today) {
        String period = YearMonth.from(today).toString();
        for (MaintenanceBillingSchedule s : schedules.findByEnabledTrue()) {
            if (today.getDayOfMonth() < s.getDayOfMonth() || period.equals(s.getLastBilledPeriod())) {
                continue;
            }
            try {
                BillingRun result = billing.startOrResumeBillingRun(s.getCommunityId(), today.getMonthValue(),
                        today.getYear(), null,
                        new IdempotentBillingService.Charges(s.getMaintenancePerSqft(), s.getFlatRate(),
                                s.getSinkingFund(), s.getWaterCharges(), s.getParkingCharges(),
                                s.isApplyGst(), false, s.getDueDays()),
                        new IdempotentBillingService.VacantFlats(s.isIncludeVacantFlats(), s.getVacantFlatsPayerEmail()));
                if ("COMPLETED".equals(result.getStatus())) {
                    s.setLastBilledPeriod(period);
                    s.setLastError(null);
                } else {
                    s.setLastError(result.getFailedFlats() + " flats could not be billed; retrying tomorrow.");
                }
            } catch (Exception e) {
                log.error("Recurring billing failed for community {}", s.getCommunityId(), e);
                String reason = String.valueOf(e.getMessage());
                s.setLastError(reason.length() > 500 ? reason.substring(0, 500) : reason);
            }
            s.setUpdatedAt(LocalDateTime.now());
            schedules.save(s);
        }
    }

    private static BigDecimal amount(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value.signum() < 0) {
            throw new InvalidInputException("Charges cannot be negative.");
        }
        return value;
    }
}
