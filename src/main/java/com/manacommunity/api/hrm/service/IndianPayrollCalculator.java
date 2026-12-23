package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.HrIncomeTaxRule;
import com.manacommunity.api.hrm.entity.HrIncomeTaxSlab;
import com.manacommunity.api.hrm.entity.HrProfessionalTaxSlab;
import com.manacommunity.api.hrm.entity.HrTaxDeclaration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * India statutory payroll arithmetic: EPF, ESI, professional tax and salary TDS.
 *
 * <p>Pure functions with no database or Spring dependency. Rates and slabs come in as arguments
 * (from {@link HrStatutoryRates} and the slab tables) so a CA can review and change them as data.
 * Not covered: income-tax surcharge (taxable income above Rs 50 lakh), the ESI daily-wage exemption
 * for the employee share, and states that collect professional tax half-yearly (Tamil Nadu).
 */
public final class IndianPayrollCalculator {

    public static final String REGIME_NEW = "NEW";
    public static final String REGIME_OLD = "OLD";

    private static final BigDecimal TEN = BigDecimal.TEN;

    private IndianPayrollCalculator() {
    }

    public record Rates(BigDecimal pfRate, BigDecimal pfWageCeiling,
                        BigDecimal esiEmployeeRate, BigDecimal esiEmployerRate, BigDecimal esiWageLimit) {
        public static final Rates DEFAULTS = new Rates(
                new BigDecimal("0.12"), new BigDecimal("15000.00"),
                new BigDecimal("0.0075"), new BigDecimal("0.0325"), new BigDecimal("21000.00"));
    }

    public record Pf(BigDecimal wage, BigDecimal employee, BigDecimal employer) {
        static final Pf NONE = new Pf(money(BigDecimal.ZERO), money(BigDecimal.ZERO), money(BigDecimal.ZERO));
    }

    public record Esi(BigDecimal employee, BigDecimal employer) {
        static final Esi NONE = new Esi(money(BigDecimal.ZERO), money(BigDecimal.ZERO));
    }

    public record TaxProjection(BigDecimal annualTaxable, BigDecimal annualTax, BigDecimal monthlyTds) {
    }

    // ---------------------------------------------------------------- EPF

    /**
     * EPF on the PF wage (basic + DA earned this month). With {@code restrictToCeiling} the wage is capped at
     * the statutory ceiling, which is what almost every employer does; otherwise both shares are on the full wage.
     */
    public static Pf pf(BigDecimal earnedBasic, BigDecimal earnedDa, boolean applicable, boolean restrictToCeiling, Rates rates) {
        if (!applicable) {
            return Pf.NONE;
        }
        BigDecimal wage = nz(earnedBasic).add(nz(earnedDa));
        if (wage.signum() <= 0) {
            return Pf.NONE;
        }
        BigDecimal base = restrictToCeiling ? wage.min(rates.pfWageCeiling()) : wage;
        BigDecimal contribution = rupees(base.multiply(rates.pfRate()), RoundingMode.HALF_UP);
        return new Pf(money(base), contribution, contribution);
    }

    // ---------------------------------------------------------------- ESI

    /**
     * Whether ESI applies this month. Coverage is decided on the contracted monthly wage, not on the pro-rated
     * pay of a short month, and once covered an employee stays covered to the end of the contribution period
     * (April-September or October-March) even if a raise takes them over the limit.
     */
    public static boolean esiCovered(BigDecimal contractedMonthlyGross, boolean coveredEarlierInPeriod, Rates rates) {
        if (coveredEarlierInPeriod) {
            return true;
        }
        BigDecimal contracted = nz(contractedMonthlyGross);
        return contracted.signum() > 0 && contracted.compareTo(rates.esiWageLimit()) <= 0;
    }

    /** ESI on the wages actually earned; each share is rounded up to the next rupee as ESIC requires. */
    public static Esi esi(BigDecimal earnedGross, boolean covered, Rates rates) {
        BigDecimal gross = nz(earnedGross);
        if (!covered || gross.signum() <= 0) {
            return Esi.NONE;
        }
        return new Esi(
                rupees(gross.multiply(rates.esiEmployeeRate()), RoundingMode.CEILING),
                rupees(gross.multiply(rates.esiEmployerRate()), RoundingMode.CEILING));
    }

    /** First day of the ESI contribution period containing the given payroll month. */
    public static LocalDate esiPeriodStart(int month, int year) {
        if (month >= 4 && month <= 9) {
            return LocalDate.of(year, 4, 1);
        }
        return month >= 10 ? LocalDate.of(year, 10, 1) : LocalDate.of(year - 1, 10, 1);
    }

    // ---------------------------------------------------------------- Professional tax

    /**
     * Professional tax from a state's slabs, or {@code null} when the state has no slabs (the caller then falls
     * back to the amount typed into the salary structure). Gender-specific rows win when the employee's gender
     * matches one; otherwise the rows without a gender apply. Only the latest effective set is used.
     */
    public static BigDecimal professionalTax(List<HrProfessionalTaxSlab> slabs, String gender,
                                             BigDecimal earnedGross, int month) {
        if (slabs == null || slabs.isEmpty()) {
            return null;
        }
        List<HrProfessionalTaxSlab> forGender = gender == null ? List.of() : slabs.stream()
                .filter(s -> s.getGender() != null && s.getGender().equalsIgnoreCase(gender.trim()))
                .toList();
        List<HrProfessionalTaxSlab> candidates = !forGender.isEmpty() ? forGender
                : slabs.stream().filter(s -> s.getGender() == null).toList();
        if (candidates.isEmpty()) {
            return null;
        }
        LocalDate latest = candidates.stream().map(HrProfessionalTaxSlab::getEffectiveFrom)
                .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        List<HrProfessionalTaxSlab> current = candidates.stream()
                .filter(s -> Objects.equals(s.getEffectiveFrom(), latest)).toList();

        BigDecimal gross = nz(earnedGross);
        if (gross.signum() <= 0) {
            return money(BigDecimal.ZERO);
        }
        for (HrProfessionalTaxSlab slab : current) {
            boolean aboveMin = gross.compareTo(nz(slab.getMinMonthlyGross())) >= 0;
            boolean belowMax = slab.getMaxMonthlyGross() == null || gross.compareTo(slab.getMaxMonthlyGross()) <= 0;
            if (aboveMin && belowMax) {
                BigDecimal amount = month == 2 && slab.getFebruaryTax() != null ? slab.getFebruaryTax() : slab.getMonthlyTax();
                return money(nz(amount));
            }
        }
        return money(BigDecimal.ZERO);
    }

    // ---------------------------------------------------------------- Income tax / TDS

    /** Financial year label for a payroll month, e.g. December 2026 -> "2026-27", February 2027 -> "2026-27". */
    public static String financialYear(int month, int year) {
        int start = month >= 4 ? year : year - 1;
        return start + "-" + String.format("%02d", (start + 1) % 100);
    }

    /** First month of the financial year that contains the given payroll month. */
    public static LocalDate financialYearStart(int month, int year) {
        return LocalDate.of(month >= 4 ? year : year - 1, 4, 1);
    }

    /** Payroll months left in the financial year, counting the current one (April -> 12, March -> 1). */
    public static int remainingMonthsInFinancialYear(int month) {
        return month >= 4 ? 16 - month : 4 - month;
    }

    /**
     * Annual tax on a taxable income: slab tax, then the 87A rebate (with marginal relief where the rule allows
     * it), then health and education cess. Rounded to the rupee.
     */
    public static BigDecimal annualTax(BigDecimal taxableIncome, List<HrIncomeTaxSlab> slabs, HrIncomeTaxRule rule) {
        BigDecimal taxable = nz(taxableIncome);
        if (taxable.signum() <= 0 || slabs == null || slabs.isEmpty() || rule == null) {
            return money(BigDecimal.ZERO);
        }
        BigDecimal tax = BigDecimal.ZERO;
        for (HrIncomeTaxSlab slab : slabs) {
            BigDecimal top = slab.getUpperLimit() == null ? taxable : taxable.min(slab.getUpperLimit());
            BigDecimal portion = top.subtract(nz(slab.getLowerLimit()));
            if (portion.signum() > 0) {
                tax = tax.add(portion.multiply(nz(slab.getRate())));
            }
        }
        if (taxable.compareTo(rule.getRebateIncomeLimit()) <= 0) {
            tax = tax.subtract(tax.min(nz(rule.getRebateMax())));
        } else if (Boolean.TRUE.equals(rule.getRebateMarginalRelief())) {
            tax = tax.min(taxable.subtract(rule.getRebateIncomeLimit()));
        }
        tax = tax.add(tax.multiply(nz(rule.getCessRate())));
        return rupees(tax, RoundingMode.HALF_UP);
    }

    /**
     * Projects the year's taxable salary and spreads the tax still owed over the remaining months.
     *
     * @param projectedGross  gross paid so far this year + this month + contracted gross for the months left
     * @param projectedPf     employee PF for the same span (counts towards 80C in the old regime)
     * @param projectedPt     professional tax for the same span (deductible in the old regime)
     * @param tdsSoFar        TDS already deducted in earlier months of this financial year
     * @param remainingMonths months left including this one
     */
    public static TaxProjection projectTds(String regime, BigDecimal projectedGross, BigDecimal projectedPf,
                                           BigDecimal projectedPt, HrTaxDeclaration declaration,
                                           List<HrIncomeTaxSlab> slabs, HrIncomeTaxRule rule,
                                           BigDecimal tdsSoFar, int remainingMonths) {
        BigDecimal deductions = nz(rule.getStandardDeduction());
        if (REGIME_OLD.equalsIgnoreCase(regime)) {
            deductions = deductions.add(nz(projectedPt));
            BigDecimal declared80c = declaration == null ? BigDecimal.ZERO : nz(declaration.getSection80c());
            BigDecimal sec80c = declared80c.add(nz(projectedPf));
            deductions = deductions.add(rule.getMax80c() == null ? sec80c : sec80c.min(rule.getMax80c()));
            if (declaration != null) {
                BigDecimal homeLoan = nz(declaration.getHomeLoanInterest());
                deductions = deductions
                        .add(nz(declaration.getSection80d()))
                        .add(nz(declaration.getHraExemption()))
                        .add(rule.getMaxHomeLoanInterest() == null ? homeLoan : homeLoan.min(rule.getMaxHomeLoanInterest()))
                        .add(nz(declaration.getOtherDeductions()));
            }
        }
        BigDecimal taxable = nz(projectedGross).subtract(deductions).max(BigDecimal.ZERO);
        // Section 288A: total income is rounded to the nearest multiple of ten rupees.
        taxable = taxable.divide(TEN, 0, RoundingMode.HALF_UP).multiply(TEN);
        BigDecimal annual = annualTax(taxable, slabs, rule);
        BigDecimal outstanding = annual.subtract(nz(tdsSoFar)).max(BigDecimal.ZERO);
        BigDecimal monthly = rupees(outstanding.divide(BigDecimal.valueOf(Math.max(1, remainingMonths)), 6, RoundingMode.HALF_UP),
                RoundingMode.HALF_UP);
        return new TaxProjection(money(taxable), annual, monthly);
    }

    // ---------------------------------------------------------------- helpers

    static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal rupees(BigDecimal value, RoundingMode mode) {
        return value.setScale(0, mode).setScale(2, RoundingMode.UNNECESSARY);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
