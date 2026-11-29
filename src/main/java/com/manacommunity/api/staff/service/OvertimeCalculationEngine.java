package com.manacommunity.api.staff.service;

import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class OvertimeCalculationEngine {

    private static final BigDecimal OT_TIER1_RATE = new BigDecimal("1.5");
    private static final BigDecimal OT_TIER2_RATE = new BigDecimal("2.0");
    private static final BigDecimal OT_TIER1_MAX_HOURS = new BigDecimal("2");
    private static final int STANDARD_HOURS_PER_DAY = 8;

    public BigDecimal calculateOtAmount(BigDecimal hourlyRate, double workedHours) {
        double ot = workedHours - STANDARD_HOURS_PER_DAY;
        if (ot <= 0) return BigDecimal.ZERO;
        double tier1 = Math.min(ot, OT_TIER1_MAX_HOURS.doubleValue());
        double tier2 = Math.max(0, ot - OT_TIER1_MAX_HOURS.doubleValue());
        BigDecimal tier1Amount = hourlyRate.multiply(BigDecimal.valueOf(tier1))
                .multiply(OT_TIER1_RATE);
        BigDecimal tier2Amount = hourlyRate.multiply(BigDecimal.valueOf(tier2))
                .multiply(OT_TIER2_RATE);
        return tier1Amount.add(tier2Amount).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal hourlyRate(BigDecimal monthlySalary) {
        // 26 working days × 8 hours
        return monthlySalary.divide(new BigDecimal("208"), 4, RoundingMode.HALF_UP);
    }
}
