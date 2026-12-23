package com.manacommunity.api.hrm;

import com.manacommunity.api.hrm.dto.HrStatutoryDtos.StatutoryProfileRequest;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.TaxDeclarationRequest;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.AttendanceStatus;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.EmploymentType;
import com.manacommunity.api.hrm.repository.*;
import com.manacommunity.api.hrm.service.HrPayrollDocumentService;
import com.manacommunity.api.hrm.service.HrPayrollService;
import com.manacommunity.api.hrm.service.HrStatutoryProfileService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.manacommunity.api.hrm.IndianPayrollCalculatorTest.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class HrStatutoryPayrollFlowTest {

    private final HrPayrollRunRepository runRepo = mock(HrPayrollRunRepository.class);
    private final HrPayslipRepository payslipRepo = mock(HrPayslipRepository.class);
    private final HrSalaryStructureRepository structureRepo = mock(HrSalaryStructureRepository.class);
    private final HrEmployeeRepository empRepo = mock(HrEmployeeRepository.class);
    private final HrAttendanceRepository attRepo = mock(HrAttendanceRepository.class);
    private final HrHolidayRepository holidayRepo = mock(HrHolidayRepository.class);
    private final HrLeaveRequestRepository leaveRepo = mock(HrLeaveRequestRepository.class);
    private final HrExpenseClaimRepository claimRepo = mock(HrExpenseClaimRepository.class);
    private final HrProfessionalTaxSlabRepository ptRepo = mock(HrProfessionalTaxSlabRepository.class);
    private final HrIncomeTaxSlabRepository taxSlabRepo = mock(HrIncomeTaxSlabRepository.class);
    private final HrIncomeTaxRuleRepository taxRuleRepo = mock(HrIncomeTaxRuleRepository.class);
    private final HrTaxDeclarationRepository declRepo = mock(HrTaxDeclarationRepository.class);

    private final HrPayrollService payroll = new HrPayrollService(runRepo, payslipRepo, structureRepo,
            mock(HrSalaryComponentRepository.class), empRepo, attRepo, holidayRepo, leaveRepo, claimRepo,
            ptRepo, taxSlabRepo, taxRuleRepo, declRepo, null);

    private final HrOrganization org = HrOrganization.builder().id(10L).organizationName("Green Leaf Salon")
            .payrollStateCode("TG").build();

    private HrEmployee employee(long id, String code, LocalDate joined) {
        return HrEmployee.builder().id(id).organization(org).employeeCode(code).firstName("Emp").lastName(code)
                .employmentType(EmploymentType.FULL_TIME).employmentStatus(EmploymentStatus.ACTIVE)
                .joiningDate(joined).build();
    }

    private HrSalaryStructure structure(HrEmployee e, String basic, String da, String hra, String tds) {
        return HrSalaryStructure.builder().organizationId(10L).employee(e).ctcAnnual(BigDecimal.ONE)
                .basicMonthly(bd(basic)).daMonthly(bd(da)).hraMonthly(bd(hra)).tdsMonthly(bd(tds))
                .professionalTaxMonthly(bd("999")) // must be ignored when the state has slabs
                .effectiveFrom(LocalDate.of(2026, 1, 1)).createdBy(1L).build();
    }

    private void presentOnWeekdays(HrEmployee e, LocalDate from, LocalDate to) {
        List<HrAttendance> rows = from.datesUntil(to.plusDays(1))
                .filter(d -> d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY)
                .map(d -> HrAttendance.builder().organizationId(10L).employee(e).attendanceDate(d)
                        .firstCheckIn(LocalTime.of(9, 0)).attendanceStatus(AttendanceStatus.PRESENT).build())
                .toList();
        when(attRepo.findByEmployeeIdAndAttendanceDateBetween(e.getId(), from, to)).thenReturn(rows);
    }

    private HrPayslip earlier(HrEmployee e, long runId, int month, int year, String gross, String tds,
                              String esiEmployee) {
        HrPayrollRun r = HrPayrollRun.builder().id(runId).organizationId(10L).payrollMonth(month).payrollYear(year)
                .status("PAID").build();
        return HrPayslip.builder().organizationId(10L).employee(e).payrollRun(r).grossSalary(bd(gross))
                .tds(bd(tds)).pfEmployee(bd("1800")).professionalTax(bd("200")).esiEmployee(bd(esiEmployee))
                .esiEmployer(BigDecimal.ZERO).build();
    }

    @Test
    @DisplayName("December run: mid-month joiner, computed TDS with earlier months, ESI continuity, state PT, manual TDS")
    void decemberRunAppliesStatutoryRules() {
        HrPayrollRun run = HrPayrollRun.builder().id(55L).organizationId(10L).payrollMonth(12).payrollYear(2026)
                .status("DRAFT").build();
        when(runRepo.findById(55L)).thenReturn(Optional.of(run));
        when(runRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(payslipRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(payslipRepo.findByEmployeeIdAndPayrollRunId(anyLong(), eq(55L))).thenReturn(Optional.empty());

        LocalDate dec1 = LocalDate.of(2026, 12, 1), dec31 = LocalDate.of(2026, 12, 31);

        // A: joins 16 Dec on a 23,000 contracted salary. Pro-rated pay is under the ESI limit; coverage is not.
        HrEmployee a = employee(201L, "A", LocalDate.of(2026, 12, 16));
        // B: 3 lakh a month in Karnataka, new regime, one earlier payslip this year (and one from last year).
        HrEmployee b = employee(202L, "B", LocalDate.of(2026, 11, 1));
        b.setWorkStateCode("KA");
        // C: raised to 22,000 but was covered by ESI in October, so stays covered until March. Manual TDS.
        HrEmployee c = employee(203L, "C", LocalDate.of(2025, 1, 1));
        c.setPfApplicable(true);

        when(empRepo.findByOrganizationIdAndEmploymentStatus(10L, EmploymentStatus.ACTIVE)).thenReturn(List.of(a, b, c));
        when(structureRepo.findFirstByEmployeeIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(eq(201L), any()))
                .thenReturn(Optional.of(structure(a, "23000", "0", "0", "0")));
        when(structureRepo.findFirstByEmployeeIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(eq(202L), any()))
                .thenReturn(Optional.of(structure(b, "300000", "0", "0", "0")));
        when(structureRepo.findFirstByEmployeeIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(eq(203L), any()))
                .thenReturn(Optional.of(structure(c, "11000", "2000", "9000", "1000")));

        presentOnWeekdays(a, LocalDate.of(2026, 12, 16), dec31);
        presentOnWeekdays(b, dec1, dec31);
        presentOnWeekdays(c, dec1, dec31);

        when(payslipRepo.findByEmployeeIdOrderByCreatedAtDesc(202L)).thenReturn(List.of(
                earlier(b, 40L, 11, 2026, "300000", "20000", "0"),
                earlier(b, 20L, 3, 2026, "999999", "99999", "0"))); // previous financial year: ignored
        when(payslipRepo.findByEmployeeIdOrderByCreatedAtDesc(203L)).thenReturn(List.of(
                earlier(c, 30L, 10, 2026, "20000", "1000", "150")));

        when(ptRepo.findByStateCodeAndIsActiveTrueAndEffectiveFromLessThanEqual(eq("TG"), any()))
                .thenReturn(IndianPayrollCalculatorTest.telangana());
        when(ptRepo.findByStateCodeAndIsActiveTrueAndEffectiveFromLessThanEqual(eq("KA"), any()))
                .thenReturn(IndianPayrollCalculatorTest.karnataka());
        when(taxRuleRepo.findByFinancialYearAndRegime("2026-27", "NEW"))
                .thenReturn(Optional.of(IndianPayrollCalculatorTest.newRule()));
        when(taxSlabRepo.findByFinancialYearAndRegimeOrderByLowerLimitAsc("2026-27", "NEW"))
                .thenReturn(IndianPayrollCalculatorTest.newSlabs());

        payroll.processPayroll(10L, 55L);

        ArgumentCaptor<HrPayslip> cap = ArgumentCaptor.forClass(HrPayslip.class);
        verify(payslipRepo, times(3)).save(cap.capture());
        Map<Long, HrPayslip> slips = cap.getAllValues().stream()
                .collect(Collectors.toMap(p -> p.getEmployee().getId(), Function.identity()));

        // December 2026 has 23 weekdays; A worked the 12 from the 16th.
        HrPayslip sa = slips.get(201L);
        assertThat(sa.getGrossSalary()).isEqualByComparingTo("12000");
        assertThat(sa.getPfWage()).isEqualByComparingTo("12000");
        assertThat(sa.getPfEmployee()).isEqualByComparingTo("1440");
        assertThat(sa.getEsiEmployee()).as("contracted 23,000 is over the ESI limit").isZero();
        assertThat(sa.getProfessionalTax()).isEqualByComparingTo("0");
        assertThat(sa.getPtBasis()).isEqualTo("SLAB");
        assertThat(sa.getTds()).isZero();
        assertThat(sa.getTdsBasis()).isEqualTo("COMPUTED");

        // B: projected 15 lakh -> taxable 14.25 lakh -> 97,500 tax; 20,000 already paid -> 77,500 over 4 months.
        HrPayslip sb = slips.get(202L);
        assertThat(sb.getGrossSalary()).isEqualByComparingTo("300000");
        assertThat(sb.getPfEmployee()).isEqualByComparingTo("1800");
        assertThat(sb.getProfessionalTax()).isEqualByComparingTo("200");
        assertThat(sb.getProjectedAnnualTaxable()).isEqualByComparingTo("1425000");
        assertThat(sb.getProjectedAnnualTax()).isEqualByComparingTo("97500");
        assertThat(sb.getTds()).isEqualByComparingTo("19375");
        assertThat(sb.getTaxRegime()).isEqualTo("NEW");
        assertThat(sb.getNetSalary()).isEqualByComparingTo("278625");

        // C: PF on basic + DA; ESI continues; Telangana PT; TDS typed into the structure wins.
        HrPayslip sc = slips.get(203L);
        assertThat(sc.getGrossSalary()).isEqualByComparingTo("22000");
        assertThat(sc.getPfEmployee()).isEqualByComparingTo("1560");
        assertThat(sc.getEsiEmployee()).isEqualByComparingTo("165");
        assertThat(sc.getEsiEmployer()).isEqualByComparingTo("715");
        assertThat(sc.getProfessionalTax()).isEqualByComparingTo("200");
        assertThat(sc.getTds()).isEqualByComparingTo("1000");
        assertThat(sc.getTdsBasis()).isEqualTo("MANUAL");
        assertThat(sc.getTotalDeductions()).isEqualByComparingTo("2925");
    }

    @Test
    @DisplayName("Salary structures can only be set for employees of the same organisation")
    void salaryStructureIsOrgScoped() {
        when(empRepo.findByIdAndOrganizationId(999L, 10L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> payroll.setSalaryStructure(10L, 999L, new HrSalaryStructure(), 1L))
                .isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> payroll.getSalaryHistory(10L, 999L)).isInstanceOf(EntityNotFoundException.class);
        verify(structureRepo, never()).save(any());
    }

    // ------------------------------------------------------------ Documents

    private final HrPayrollDocumentService docs = new HrPayrollDocumentService(payslipRepo, runRepo);

    @Test
    @DisplayName("Bank advice lists ready and missing rows, totals only ready ones, and defuses formulas")
    void bankAdvice() {
        HrPayrollRun run = HrPayrollRun.builder().id(70L).organizationId(10L).payrollMonth(12).payrollYear(2026)
                .status("APPROVED").build();
        when(runRepo.findById(70L)).thenReturn(Optional.of(run));
        HrEmployee ready = employee(301L, "E1", LocalDate.of(2025, 1, 1));
        ready.setBankAccountNumber("001234567890");
        ready.setBankIfsc("HDFC0001234");
        ready.setBankAccountName("=HYPERLINK(\"x\")");
        HrEmployee missing = employee(302L, "E2", LocalDate.of(2025, 1, 1));
        HrEmployee zero = employee(303L, "E3", LocalDate.of(2025, 1, 1));
        when(payslipRepo.findByPayrollRunId(70L)).thenReturn(List.of(
                HrPayslip.builder().organizationId(10L).employee(ready).payrollRun(run).netSalary(bd("25000.50")).build(),
                HrPayslip.builder().organizationId(10L).employee(missing).payrollRun(run).netSalary(bd("18000")).build(),
                HrPayslip.builder().organizationId(10L).employee(zero).payrollRun(run).netSalary(BigDecimal.ZERO).build()));

        HrPayrollDocumentService.BankAdvice advice = docs.bankAdvice(10L, 70L);
        String[] lines = advice.csv().split("\n");
        assertThat(lines).hasSize(3);
        assertThat(lines[1]).contains("\"001234567890\"", "\"HDFC0001234\"", "25000.50", "\"Salary December 2026\"", "READY")
                .contains("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(lines[2]).endsWith("MISSING_BANK_DETAILS");
        assertThat(advice.missingBankDetails()).isEqualTo(1);
        assertThat(advice.readyTotal()).isEqualByComparingTo("25000.50");
        assertThat(advice.fileName()).isEqualTo("bank-advice-2026-12.csv");

        run.setStatus("PROCESSED");
        assertThatThrownBy(() -> docs.bankAdvice(10L, 70L)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> docs.bankAdvice(11L, 70L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Payslip PDF renders for a payslip of the organisation only")
    void payslipPdf() {
        HrEmployee e = employee(401L, "P1", LocalDate.of(2025, 1, 1));
        e.setPanNumber("ABCDE1234F");
        HrPayrollRun run = HrPayrollRun.builder().id(80L).organizationId(10L).payrollMonth(12).payrollYear(2026).build();
        HrPayslip slip = HrPayslip.builder().id(900L).organizationId(10L).employee(e).payrollRun(run)
                .basicSalary(bd("15000")).grossSalary(bd("20000")).totalDeductions(bd("2150"))
                .netSalary(bd("17850")).projectedAnnualTax(bd("0")).projectedAnnualTaxable(bd("165000")).build();
        when(payslipRepo.findById(900L)).thenReturn(Optional.of(slip));

        byte[] pdf = docs.payslipPdf(10L, 900L);
        assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(800);
        assertThatThrownBy(() -> docs.payslipPdf(11L, 900L)).isInstanceOf(AccessDeniedException.class);
    }

    // ------------------------------------------------------------ Statutory profile

    private final HrOrganizationRepository orgRepo = mock(HrOrganizationRepository.class);
    private final HrStatutoryProfileService profiles = new HrStatutoryProfileService(empRepo, orgRepo, declRepo);

    @Test
    @DisplayName("Statutory profile validates numbers, stores them upper-cased and returns them masked")
    void statutoryProfile() {
        HrEmployee e = employee(501L, "S1", LocalDate.of(2025, 1, 1));
        when(empRepo.findByIdAndOrganizationId(501L, 10L)).thenReturn(Optional.of(e));
        when(empRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        var res = profiles.updateProfile(10L, 501L, new StatutoryProfileRequest("female", "tg", "old", true,
                "abcde1234f", "100200300400", null, "Emp S1", "0012 3456 7890", "hdfc0001234"));
        assertThat(e.getPanNumber()).isEqualTo("ABCDE1234F");
        assertThat(e.getBankAccountNumber()).isEqualTo("001234567890");
        assertThat(e.getTaxRegime()).isEqualTo("OLD");
        assertThat(e.getGender()).isEqualTo("FEMALE");
        assertThat(res.panMasked()).isEqualTo("XXXXXX234F");
        assertThat(res.bankAccountMasked()).isEqualTo("XXXXXXXX7890");
        assertThat(res.bankDetailsComplete()).isTrue();

        assertThatThrownBy(() -> profiles.updateProfile(10L, 501L, new StatutoryProfileRequest(
                null, null, null, null, "ABC123", null, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> profiles.updateProfile(10L, 501L, new StatutoryProfileRequest(
                null, null, null, null, null, null, null, null, null, "HDFC1234567")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> profiles.updateProfile(10L, 501L, new StatutoryProfileRequest(
                null, null, "BOTH", null, null, null, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);

        when(empRepo.findByIdAndOrganizationId(501L, 11L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> profiles.getProfile(11L, 501L)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @DisplayName("Tax declarations reject negative amounts and malformed financial years")
    void taxDeclarations() {
        HrEmployee e = employee(601L, "T1", LocalDate.of(2025, 1, 1));
        when(empRepo.findByIdAndOrganizationId(601L, 10L)).thenReturn(Optional.of(e));
        when(declRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        var saved = profiles.saveDeclaration(10L, 601L, new TaxDeclarationRequest("2026-27", "OLD",
                bd("150000"), bd("25000"), null, null, null));
        assertThat(saved.financialYear()).isEqualTo("2026-27");
        assertThat(saved.section80c()).isEqualByComparingTo("150000");
        assertThat(saved.taxRegime()).isEqualTo("OLD");

        assertThatThrownBy(() -> profiles.saveDeclaration(10L, 601L, new TaxDeclarationRequest("2026-28", null,
                null, null, null, null, null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> profiles.saveDeclaration(10L, 601L, new TaxDeclarationRequest("2026-27", null,
                bd("-1"), null, null, null, null))).isInstanceOf(IllegalArgumentException.class);
    }
}
