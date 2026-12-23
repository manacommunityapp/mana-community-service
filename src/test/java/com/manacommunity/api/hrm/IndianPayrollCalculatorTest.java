package com.manacommunity.api.hrm;

import com.manacommunity.api.hrm.entity.HrIncomeTaxRule;
import com.manacommunity.api.hrm.entity.HrIncomeTaxSlab;
import com.manacommunity.api.hrm.entity.HrProfessionalTaxSlab;
import com.manacommunity.api.hrm.entity.HrTaxDeclaration;
import com.manacommunity.api.hrm.service.IndianPayrollCalculator;
import com.manacommunity.api.hrm.service.IndianPayrollCalculator.Rates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IndianPayrollCalculatorTest {

    private static final Rates R = Rates.DEFAULTS;

    static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    // ------------------------------------------------------------ EPF

    @Test
    @DisplayName("PF wage is basic + DA, capped at the ceiling only when the organisation restricts it")
    void pfIncludesDaAndRespectsCeiling() {
        var capped = IndianPayrollCalculator.pf(bd("20000"), bd("5000"), true, true, R);
        assertThat(capped.wage()).isEqualByComparingTo("15000");
        assertThat(capped.employee()).isEqualByComparingTo("1800");
        assertThat(capped.employer()).isEqualByComparingTo("1800");

        var full = IndianPayrollCalculator.pf(bd("20000"), bd("5000"), true, false, R);
        assertThat(full.wage()).isEqualByComparingTo("25000");
        assertThat(full.employee()).isEqualByComparingTo("3000");

        var withDa = IndianPayrollCalculator.pf(bd("10000"), bd("2000"), true, true, R);
        assertThat(withDa.employee()).isEqualByComparingTo("1440");

        assertThat(IndianPayrollCalculator.pf(bd("10000"), bd("2000"), false, true, R).employee()).isZero();
        assertThat(IndianPayrollCalculator.pf(BigDecimal.ZERO, null, true, true, R).employee()).isZero();
    }

    @Test
    @DisplayName("PF is rounded to the nearest rupee")
    void pfRoundsToRupee() {
        assertThat(IndianPayrollCalculator.pf(bd("10004.20"), null, true, true, R).employee())
                .isEqualByComparingTo("1201"); // 1200.504
    }

    // ------------------------------------------------------------ ESI

    @Test
    @DisplayName("ESI coverage uses the contracted wage, not a short month's pro-rated pay")
    void esiCoverageUsesContractedWage() {
        assertThat(IndianPayrollCalculator.esiCovered(bd("25000"), false, R)).isFalse();
        assertThat(IndianPayrollCalculator.esiCovered(bd("21000"), false, R)).isTrue();
        assertThat(IndianPayrollCalculator.esiCovered(bd("21000.01"), false, R)).isFalse();
        assertThat(IndianPayrollCalculator.esiCovered(bd("23000"), true, R))
                .as("stays covered until the contribution period ends").isTrue();
        assertThat(IndianPayrollCalculator.esiCovered(BigDecimal.ZERO, false, R)).isFalse();
    }

    @Test
    @DisplayName("ESI shares are rounded up to the next rupee")
    void esiRoundsUp() {
        var esi = IndianPayrollCalculator.esi(bd("20000.40"), true, R);
        assertThat(esi.employee()).isEqualByComparingTo("151"); // 150.003
        assertThat(esi.employer()).isEqualByComparingTo("651"); // 650.013
        assertThat(IndianPayrollCalculator.esi(bd("20000"), false, R).employee()).isZero();
    }

    @Test
    void esiContributionPeriods() {
        assertThat(IndianPayrollCalculator.esiPeriodStart(2, 2027)).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(IndianPayrollCalculator.esiPeriodStart(5, 2026)).isEqualTo(LocalDate.of(2026, 4, 1));
        assertThat(IndianPayrollCalculator.esiPeriodStart(9, 2026)).isEqualTo(LocalDate.of(2026, 4, 1));
        assertThat(IndianPayrollCalculator.esiPeriodStart(11, 2026)).isEqualTo(LocalDate.of(2026, 10, 1));
    }

    // ------------------------------------------------------------ Professional tax

    static HrProfessionalTaxSlab slab(String state, String gender, String min, String max, String tax, String feb) {
        return HrProfessionalTaxSlab.builder().stateCode(state).gender(gender)
                .minMonthlyGross(bd(min)).maxMonthlyGross(max == null ? null : bd(max))
                .monthlyTax(bd(tax)).februaryTax(feb == null ? null : bd(feb))
                .effectiveFrom(LocalDate.of(2025, 4, 1)).isActive(true).build();
    }

    static List<HrProfessionalTaxSlab> telangana() {
        return List.of(slab("TG", null, "0", "15000", "0", null),
                slab("TG", null, "15000.01", "20000", "150", null),
                slab("TG", null, "20000.01", null, "200", null));
    }

    static List<HrProfessionalTaxSlab> karnataka() {
        return List.of(slab("KA", null, "0", "24999.99", "0", null),
                slab("KA", null, "25000", null, "200", "300"));
    }

    @Test
    @DisplayName("PT follows the state slab boundaries")
    void ptSlabBoundaries() {
        assertThat(IndianPayrollCalculator.professionalTax(telangana(), null, bd("15000"), 6)).isEqualByComparingTo("0");
        assertThat(IndianPayrollCalculator.professionalTax(telangana(), null, bd("15000.01"), 6)).isEqualByComparingTo("150");
        assertThat(IndianPayrollCalculator.professionalTax(telangana(), null, bd("20000"), 6)).isEqualByComparingTo("150");
        assertThat(IndianPayrollCalculator.professionalTax(telangana(), null, bd("20000.01"), 6)).isEqualByComparingTo("200");
        assertThat(IndianPayrollCalculator.professionalTax(telangana(), null, BigDecimal.ZERO, 6)).isEqualByComparingTo("0");
        assertThat(IndianPayrollCalculator.professionalTax(List.of(), null, bd("50000"), 6))
                .as("no slabs: caller falls back to the salary structure").isNull();
    }

    @Test
    @DisplayName("February PT and gender-specific slabs")
    void ptFebruaryAndGender() {
        assertThat(IndianPayrollCalculator.professionalTax(karnataka(), null, bd("30000"), 2)).isEqualByComparingTo("300");
        assertThat(IndianPayrollCalculator.professionalTax(karnataka(), null, bd("30000"), 3)).isEqualByComparingTo("200");

        List<HrProfessionalTaxSlab> mh = List.of(
                slab("MH", null, "0", "7500", "0", null),
                slab("MH", null, "7500.01", "10000", "175", null),
                slab("MH", null, "10000.01", null, "200", "300"),
                slab("MH", "FEMALE", "0", "25000", "0", null),
                slab("MH", "FEMALE", "25000.01", null, "200", "300"));
        assertThat(IndianPayrollCalculator.professionalTax(mh, "female", bd("20000"), 6)).isEqualByComparingTo("0");
        assertThat(IndianPayrollCalculator.professionalTax(mh, "MALE", bd("20000"), 6)).isEqualByComparingTo("200");
        assertThat(IndianPayrollCalculator.professionalTax(mh, null, bd("9000"), 6)).isEqualByComparingTo("175");
    }

    @Test
    @DisplayName("Only the latest effective slab set is used")
    void ptLatestEffectiveSet() {
        List<HrProfessionalTaxSlab> slabs = new ArrayList<>(telangana());
        HrProfessionalTaxSlab revised = slab("TG", null, "0", null, "250", null);
        revised.setEffectiveFrom(LocalDate.of(2026, 4, 1));
        slabs.add(revised);
        assertThat(IndianPayrollCalculator.professionalTax(slabs, null, bd("10000"), 6)).isEqualByComparingTo("250");
    }

    // ------------------------------------------------------------ Income tax

    static List<HrIncomeTaxSlab> newSlabs() {
        String[][] rows = {{"0", "400000", "0"}, {"400000", "800000", "0.05"}, {"800000", "1200000", "0.10"},
                {"1200000", "1600000", "0.15"}, {"1600000", "2000000", "0.20"}, {"2000000", "2400000", "0.25"},
                {"2400000", null, "0.30"}};
        List<HrIncomeTaxSlab> list = new ArrayList<>();
        for (String[] r : rows) {
            list.add(HrIncomeTaxSlab.builder().financialYear("2026-27").regime("NEW").lowerLimit(bd(r[0]))
                    .upperLimit(r[1] == null ? null : bd(r[1])).rate(bd(r[2])).build());
        }
        return list;
    }

    static List<HrIncomeTaxSlab> oldSlabs() {
        String[][] rows = {{"0", "250000", "0"}, {"250000", "500000", "0.05"}, {"500000", "1000000", "0.20"},
                {"1000000", null, "0.30"}};
        List<HrIncomeTaxSlab> list = new ArrayList<>();
        for (String[] r : rows) {
            list.add(HrIncomeTaxSlab.builder().financialYear("2026-27").regime("OLD").lowerLimit(bd(r[0]))
                    .upperLimit(r[1] == null ? null : bd(r[1])).rate(bd(r[2])).build());
        }
        return list;
    }

    static HrIncomeTaxRule newRule() {
        return HrIncomeTaxRule.builder().financialYear("2026-27").regime("NEW").standardDeduction(bd("75000"))
                .rebateIncomeLimit(bd("1200000")).rebateMax(bd("60000")).rebateMarginalRelief(true)
                .cessRate(bd("0.04")).build();
    }

    static HrIncomeTaxRule oldRule() {
        return HrIncomeTaxRule.builder().financialYear("2026-27").regime("OLD").standardDeduction(bd("50000"))
                .rebateIncomeLimit(bd("500000")).rebateMax(bd("12500")).rebateMarginalRelief(false)
                .cessRate(bd("0.04")).max80c(bd("150000")).maxHomeLoanInterest(bd("200000")).build();
    }

    @Test
    void financialYearAndRemainingMonths() {
        assertThat(IndianPayrollCalculator.financialYear(12, 2026)).isEqualTo("2026-27");
        assertThat(IndianPayrollCalculator.financialYear(2, 2027)).isEqualTo("2026-27");
        assertThat(IndianPayrollCalculator.financialYear(4, 2026)).isEqualTo("2026-27");
        assertThat(IndianPayrollCalculator.financialYear(3, 2026)).isEqualTo("2025-26");
        assertThat(IndianPayrollCalculator.financialYear(12, 2099)).isEqualTo("2099-00");
        assertThat(IndianPayrollCalculator.remainingMonthsInFinancialYear(4)).isEqualTo(12);
        assertThat(IndianPayrollCalculator.remainingMonthsInFinancialYear(12)).isEqualTo(4);
        assertThat(IndianPayrollCalculator.remainingMonthsInFinancialYear(1)).isEqualTo(3);
        assertThat(IndianPayrollCalculator.remainingMonthsInFinancialYear(3)).isEqualTo(1);
    }

    @Test
    @DisplayName("New regime: full rebate up to 12 lakh, marginal relief just above, cess on top")
    void newRegimeTax() {
        assertThat(IndianPayrollCalculator.annualTax(bd("1200000"), newSlabs(), newRule())).isEqualByComparingTo("0");
        // slab tax 61,500 capped by marginal relief at 10,000, + 4% cess
        assertThat(IndianPayrollCalculator.annualTax(bd("1210000"), newSlabs(), newRule())).isEqualByComparingTo("10400");
        assertThat(IndianPayrollCalculator.annualTax(bd("1600000"), newSlabs(), newRule())).isEqualByComparingTo("124800");
        assertThat(IndianPayrollCalculator.annualTax(bd("2500000"), newSlabs(), newRule())).isEqualByComparingTo("343200");
        assertThat(IndianPayrollCalculator.annualTax(BigDecimal.ZERO, newSlabs(), newRule())).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Old regime: rebate up to 5 lakh and no marginal relief above it")
    void oldRegimeTax() {
        assertThat(IndianPayrollCalculator.annualTax(bd("500000"), oldSlabs(), oldRule())).isEqualByComparingTo("0");
        assertThat(IndianPayrollCalculator.annualTax(bd("600000"), oldSlabs(), oldRule())).isEqualByComparingTo("33800");
        assertThat(IndianPayrollCalculator.annualTax(bd("1200000"), oldSlabs(), oldRule())).isEqualByComparingTo("179400");
    }

    @Test
    @DisplayName("New regime TDS spreads the tax still owed over the months left")
    void projectTdsNewRegime() {
        var p = IndianPayrollCalculator.projectTds("NEW", bd("1500000"), bd("21600"), bd("2400"), null,
                newSlabs(), newRule(), bd("60000"), 4);
        assertThat(p.annualTaxable()).isEqualByComparingTo("1425000");
        assertThat(p.annualTax()).isEqualByComparingTo("97500");
        assertThat(p.monthlyTds()).isEqualByComparingTo("9375");

        var overpaid = IndianPayrollCalculator.projectTds("NEW", bd("1500000"), null, null, null,
                newSlabs(), newRule(), bd("120000"), 2);
        assertThat(overpaid.monthlyTds()).as("never negative").isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Old regime TDS applies declarations, the 80C cap (with PF) and the home-loan cap")
    void projectTdsOldRegime() {
        HrTaxDeclaration decl = HrTaxDeclaration.builder().financialYear("2026-27")
                .section80c(bd("140000")).section80d(bd("25000")).hraExemption(bd("60000"))
                .homeLoanInterest(bd("250000")).otherDeductions(BigDecimal.ZERO).build();
        var p = IndianPayrollCalculator.projectTds("OLD", bd("1000000"), bd("21600"), bd("2400"), decl,
                oldSlabs(), oldRule(), BigDecimal.ZERO, 12);
        // 1,000,000 - (50,000 std + 2,400 PT + 150,000 80C + 25,000 80D + 60,000 HRA + 200,000 home loan)
        assertThat(p.annualTaxable()).isEqualByComparingTo("512600");
        assertThat(p.annualTax()).isEqualByComparingTo("15621");
        assertThat(p.monthlyTds()).isEqualByComparingTo("1302");

        var newRegimeIgnoresDeclarations = IndianPayrollCalculator.projectTds("NEW", bd("1000000"), bd("21600"),
                bd("2400"), decl, newSlabs(), newRule(), BigDecimal.ZERO, 12);
        assertThat(newRegimeIgnoresDeclarations.annualTaxable()).isEqualByComparingTo("925000");
        assertThat(newRegimeIgnoresDeclarations.annualTax()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Taxable income is rounded to the nearest ten rupees")
    void taxableRoundedToTen() {
        var p = IndianPayrollCalculator.projectTds("NEW", bd("1300005"), null, null, null,
                newSlabs(), newRule(), BigDecimal.ZERO, 1);
        assertThat(p.annualTaxable()).isEqualByComparingTo("1225010");
    }
}
