package com.manacommunity.api.hrm.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * EPF and ESI rates, read from configuration so they can change without a release.
 * Defaults are the rates in force in 2026; have them reviewed by a CA before relying on them.
 */
@Component
public class HrStatutoryRates {

    private final IndianPayrollCalculator.Rates rates;

    public HrStatutoryRates(
            @Value("${hrm.payroll.pf-rate:0.12}") BigDecimal pfRate,
            @Value("${hrm.payroll.pf-wage-ceiling:15000.00}") BigDecimal pfWageCeiling,
            @Value("${hrm.payroll.esi-employee-rate:0.0075}") BigDecimal esiEmployeeRate,
            @Value("${hrm.payroll.esi-employer-rate:0.0325}") BigDecimal esiEmployerRate,
            @Value("${hrm.payroll.esi-wage-limit:21000.00}") BigDecimal esiWageLimit) {
        this.rates = new IndianPayrollCalculator.Rates(pfRate, pfWageCeiling, esiEmployeeRate, esiEmployerRate, esiWageLimit);
    }

    public IndianPayrollCalculator.Rates rates() {
        return rates;
    }
}
