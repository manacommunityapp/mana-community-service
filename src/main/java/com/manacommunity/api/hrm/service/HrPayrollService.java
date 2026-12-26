package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.AttendanceStatus;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.LeaveApprovalStatus;
import com.manacommunity.api.hrm.repository.*;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class HrPayrollService {

    private final HrPayrollRunRepository payrollRunRepository;
    private final HrPayslipRepository payslipRepository;
    private final HrSalaryStructureRepository salaryStructureRepository;
    private final HrSalaryComponentRepository componentRepository;
    private final HrEmployeeRepository employeeRepository;
    private final HrAttendanceRepository attendanceRepository;
    private final HrHolidayRepository holidayRepository;
    private final HrLeaveRequestRepository leaveRequestRepository;
    private final HrExpenseClaimRepository expenseClaimRepository;
    private final HrProfessionalTaxSlabRepository ptSlabRepository;
    private final HrIncomeTaxSlabRepository taxSlabRepository;
    private final HrIncomeTaxRuleRepository taxRuleRepository;
    private final HrTaxDeclarationRepository taxDeclarationRepository;
    private final IndianPayrollCalculator.Rates rates;
    @Autowired(required = false)
    private HrNotifier notifier;
    @Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;
    @Autowired(required = false)
    private HrOrganizationRepository organizationRepository;
    @Autowired(required = false)
    private HrEmployeeRoleRepository roleRepository;
    @Autowired(required = false)
    private com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository journalEntryRepository;

    static final String ACCRUAL_DOC = "HR_PAYROLL_ACCRUAL";
    static final String PAYMENT_DOC = "HR_PAYROLL_PAYMENT";

    public HrPayrollService(
            HrPayrollRunRepository payrollRunRepository,
            HrPayslipRepository payslipRepository,
            HrSalaryStructureRepository salaryStructureRepository,
            HrSalaryComponentRepository componentRepository,
            HrEmployeeRepository employeeRepository,
            HrAttendanceRepository attendanceRepository) {
        this(payrollRunRepository, payslipRepository, salaryStructureRepository, componentRepository,
                employeeRepository, attendanceRepository, null, null, null);
    }

    public HrPayrollService(
            HrPayrollRunRepository payrollRunRepository,
            HrPayslipRepository payslipRepository,
            HrSalaryStructureRepository salaryStructureRepository,
            HrSalaryComponentRepository componentRepository,
            HrEmployeeRepository employeeRepository,
            HrAttendanceRepository attendanceRepository,
            HrHolidayRepository holidayRepository,
            HrLeaveRequestRepository leaveRequestRepository,
            HrExpenseClaimRepository expenseClaimRepository) {
        this(payrollRunRepository, payslipRepository, salaryStructureRepository, componentRepository,
                employeeRepository, attendanceRepository, holidayRepository, leaveRequestRepository,
                expenseClaimRepository, null, null, null, null, null);
    }

    @Autowired
    public HrPayrollService(
            HrPayrollRunRepository payrollRunRepository,
            HrPayslipRepository payslipRepository,
            HrSalaryStructureRepository salaryStructureRepository,
            HrSalaryComponentRepository componentRepository,
            HrEmployeeRepository employeeRepository,
            HrAttendanceRepository attendanceRepository,
            @Autowired(required = false) HrHolidayRepository holidayRepository,
            @Autowired(required = false) HrLeaveRequestRepository leaveRequestRepository,
            @Autowired(required = false) HrExpenseClaimRepository expenseClaimRepository,
            @Autowired(required = false) HrProfessionalTaxSlabRepository ptSlabRepository,
            @Autowired(required = false) HrIncomeTaxSlabRepository taxSlabRepository,
            @Autowired(required = false) HrIncomeTaxRuleRepository taxRuleRepository,
            @Autowired(required = false) HrTaxDeclarationRepository taxDeclarationRepository,
            @Autowired(required = false) HrStatutoryRates statutoryRates) {
        this.ptSlabRepository = ptSlabRepository;
        this.taxSlabRepository = taxSlabRepository;
        this.taxRuleRepository = taxRuleRepository;
        this.taxDeclarationRepository = taxDeclarationRepository;
        this.rates = statutoryRates != null ? statutoryRates.rates() : IndianPayrollCalculator.Rates.DEFAULTS;
        this.payrollRunRepository = payrollRunRepository;
        this.payslipRepository = payslipRepository;
        this.salaryStructureRepository = salaryStructureRepository;
        this.componentRepository = componentRepository;
        this.employeeRepository = employeeRepository;
        this.attendanceRepository = attendanceRepository;
        this.holidayRepository = holidayRepository;
        this.leaveRequestRepository = leaveRequestRepository;
        this.expenseClaimRepository = expenseClaimRepository;
    }

    @Transactional
    public HrPayrollRun createRun(Long orgId, int month, int year, Long createdBy) {
        if (payrollRunRepository.findByOrganizationIdAndPayrollMonthAndPayrollYear(orgId, month, year).isPresent()) {
            throw new IllegalStateException("Payroll run already exists for " + month + "/" + year);
        }
        return payrollRunRepository.save(HrPayrollRun.builder()
            .organizationId(orgId)
            .payrollMonth(month)
            .payrollYear(year)
            .processedBy(createdBy)
            .build());
    }

    /** Processes the run and records who did it, so someone else can approve it. */
    @Transactional
    public HrPayrollRun processPayroll(Long orgId, Long runId, Long processedBy) {
        HrPayrollRun run = payrollRunRepository.findById(runId)
            .orElseThrow(() -> new EntityNotFoundException("Payroll run not found"));
        if (processedBy != null && run.getOrganizationId().equals(orgId)) {
            run.setProcessedBy(processedBy);
        }
        return processPayroll(orgId, runId);
    }

    @Transactional
    public HrPayrollRun processPayroll(Long orgId, Long runId) {
        HrPayrollRun run = payrollRunRepository.findById(runId)
            .orElseThrow(() -> new EntityNotFoundException("Payroll run not found"));
        if (!run.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        if (!"DRAFT".equals(run.getStatus())) throw new IllegalStateException("Only DRAFT runs can be processed");

        List<HrEmployee> employees = employeeRepository.findByOrganizationIdAndEmploymentStatus(orgId, EmploymentStatus.ACTIVE);
        LocalDate periodStart = LocalDate.of(run.getPayrollYear(), run.getPayrollMonth(), 1);
        LocalDate periodEnd = periodStart.withDayOfMonth(periodStart.lengthOfMonth());
        Set<LocalDate> mandatoryHolidays = loadMandatoryHolidays(orgId, periodStart, periodEnd);
        int workingDays = countWorkingDays(periodStart, periodEnd, mandatoryHolidays);

        BigDecimal totalGross = BigDecimal.ZERO;
        BigDecimal totalDeductions = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;
        int processedCount = 0;

        for (HrEmployee emp : employees) {
            HrSalaryStructure structure = salaryStructureRepository
                .findFirstByEmployeeIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(emp.getId(), periodEnd)
                .orElse(null);
            if (structure == null) continue;

            LocalDate effectiveStart = (emp.getJoiningDate() != null && emp.getJoiningDate().isAfter(periodStart))
                ? emp.getJoiningDate() : periodStart;
            LocalDate effectiveEnd = (emp.getExitDate() != null && emp.getExitDate().isBefore(periodEnd))
                ? emp.getExitDate() : periodEnd;
            if (effectiveStart.isAfter(effectiveEnd)) {
                continue;
            }

            int activeWorkingDays = countWorkingDays(effectiveStart, effectiveEnd, mandatoryHolidays);
            BigDecimal paidCredit = computePaidDayCredits(orgId, emp.getId(), effectiveStart, effectiveEnd, mandatoryHolidays);
            BigDecimal cappedPaidCredit = paidCredit.min(BigDecimal.valueOf(activeWorkingDays));
            int paidDays = cappedPaidCredit.setScale(0, RoundingMode.HALF_UP).intValue();
            int lopDays = Math.max(0, activeWorkingDays - paidDays);

            BigDecimal ratio = workingDays > 0
                ? cappedPaidCredit.divide(BigDecimal.valueOf(workingDays), 6, RoundingMode.HALF_UP)
                : BigDecimal.ONE;

            BigDecimal basic = prorate(structure.getBasicMonthly(), ratio);
            BigDecimal hra = prorate(structure.getHraMonthly(), ratio);
            BigDecimal da = prorate(structure.getDaMonthly(), ratio);
            BigDecimal special = prorate(structure.getSpecialAllowanceMonthly(), ratio);
            BigDecimal other = prorate(structure.getOtherAllowancesMonthly(), ratio);
            BigDecimal gross = basic.add(hra).add(da).add(special).add(other);

            // India statutory deductions. Rates and slabs are data (HrStatutoryRates, slab tables);
            // have a CA review them before production use.
            HrOrganization org = emp.getOrganization();
            boolean restrictPf = org == null || !Boolean.FALSE.equals(org.getPfRestrictToWageCeiling());
            List<HrPayslip> earlierThisYear = earlierPayslipsThisFinancialYear(orgId, emp.getId(), run);

            IndianPayrollCalculator.Pf pf = IndianPayrollCalculator.pf(
                    basic, da, !Boolean.FALSE.equals(emp.getPfApplicable()), restrictPf, rates);
            BigDecimal pfEmp = pf.employee();
            BigDecimal pfEmr = pf.employer();

            BigDecimal contractedGross = contractedMonthlyGross(structure);
            boolean esiCovered = IndianPayrollCalculator.esiCovered(
                    contractedGross, coveredByEsiEarlierInPeriod(earlierThisYear, run), rates);
            IndianPayrollCalculator.Esi esi = IndianPayrollCalculator.esi(gross, esiCovered, rates);
            BigDecimal esiEmp = esi.employee();
            BigDecimal esiEmr = esi.employer();

            String ptBasis = "NONE";
            BigDecimal pt = slabProfessionalTax(emp, gross, run.getPayrollMonth(), periodEnd);
            if (pt != null) {
                ptBasis = "SLAB";
            } else if (gross.signum() > 0 && structure.getProfessionalTaxMonthly() != null
                    && structure.getProfessionalTaxMonthly().signum() > 0) {
                pt = structure.getProfessionalTaxMonthly().setScale(2, RoundingMode.HALF_UP);
                ptBasis = "MANUAL";
            } else {
                pt = BigDecimal.ZERO.setScale(2);
            }

            String regime = IndianPayrollCalculator.REGIME_OLD.equalsIgnoreCase(emp.getTaxRegime())
                    ? IndianPayrollCalculator.REGIME_OLD : IndianPayrollCalculator.REGIME_NEW;
            String tdsBasis = "NONE";
            BigDecimal tds = BigDecimal.ZERO.setScale(2);
            IndianPayrollCalculator.TaxProjection projection = null;
            if (structure.getTdsMonthly() != null && structure.getTdsMonthly().signum() > 0) {
                tds = prorate(structure.getTdsMonthly(), ratio);
                tdsBasis = "MANUAL";
            } else if (gross.signum() > 0) {
                projection = projectTds(emp, structure, run, regime, gross, pfEmp, pt, contractedGross,
                        restrictPf, earlierThisYear);
                if (projection != null) {
                    tds = projection.monthlyTds();
                    tdsBasis = "COMPUTED";
                }
            }
            BigDecimal totalDed = pfEmp.add(esiEmp).add(pt).add(tds);
            BigDecimal reimbursements = collectApprovedReimbursements(orgId, emp.getId(), periodEnd, runId);
            BigDecimal net = gross.subtract(totalDed).add(reimbursements);

            HrPayslip payslip = payslipRepository.findByEmployeeIdAndPayrollRunId(emp.getId(), runId)
                .orElseGet(() -> HrPayslip.builder()
                    .organizationId(orgId).employee(emp).payrollRun(run).build());

            payslip.setWorkingDays(workingDays);
            payslip.setPaidDays(paidDays);
            payslip.setLossOfPayDays(lopDays);
            payslip.setBasicSalary(basic);
            payslip.setHra(hra);
            payslip.setDa(da);
            payslip.setSpecialAllowance(special);
            payslip.setOtherAllowances(other);
            payslip.setGrossSalary(gross);
            payslip.setPfEmployee(pfEmp);
            payslip.setPfEmployer(pfEmr);
            payslip.setEsiEmployee(esiEmp);
            payslip.setEsiEmployer(esiEmr);
            payslip.setProfessionalTax(pt);
            payslip.setTds(tds);
            payslip.setTotalDeductions(totalDed);
            payslip.setReimbursementsPaid(reimbursements);
            payslip.setNetSalary(net);
            payslip.setPfWage(pf.wage());
            payslip.setPtBasis(ptBasis);
            payslip.setTdsBasis(tdsBasis);
            payslip.setTaxRegime(regime);
            payslip.setProjectedAnnualTaxable(projection != null ? projection.annualTaxable() : null);
            payslip.setProjectedAnnualTax(projection != null ? projection.annualTax() : null);
            payslipRepository.save(payslip);

            totalGross = totalGross.add(gross);
            totalDeductions = totalDeductions.add(totalDed);
            totalNet = totalNet.add(net);
            processedCount++;
        }

        run.setStatus("PROCESSED");
        run.setTotalGross(totalGross);
        run.setTotalDeductions(totalDeductions);
        run.setTotalNet(totalNet);
        run.setEmployeeCount(processedCount);
        run.setProcessedAt(LocalDateTime.now());
        return payrollRunRepository.save(run);
    }

    private static BigDecimal contractedMonthlyGross(HrSalaryStructure s) {
        return IndianPayrollCalculator.nz(s.getBasicMonthly())
                .add(IndianPayrollCalculator.nz(s.getHraMonthly()))
                .add(IndianPayrollCalculator.nz(s.getDaMonthly()))
                .add(IndianPayrollCalculator.nz(s.getSpecialAllowanceMonthly()))
                .add(IndianPayrollCalculator.nz(s.getOtherAllowancesMonthly()));
    }

    private static LocalDate periodOf(HrPayrollRun r) {
        return LocalDate.of(r.getPayrollYear(), r.getPayrollMonth(), 1);
    }

    /** This employee's payslips from earlier runs of the same organisation in the current financial year. */
    private List<HrPayslip> earlierPayslipsThisFinancialYear(Long orgId, Long employeeId, HrPayrollRun run) {
        LocalDate current = periodOf(run);
        LocalDate fyStart = IndianPayrollCalculator.financialYearStart(run.getPayrollMonth(), run.getPayrollYear());
        List<HrPayslip> all = payslipRepository.findByEmployeeIdOrderByCreatedAtDesc(employeeId);
        if (all == null) {
            return List.of();
        }
        return all.stream()
                .filter(p -> p.getPayrollRun() != null && !Objects.equals(p.getPayrollRun().getId(), run.getId()))
                .filter(p -> Objects.equals(p.getOrganizationId(), orgId))
                .filter(p -> {
                    LocalDate d = periodOf(p.getPayrollRun());
                    return !d.isBefore(fyStart) && d.isBefore(current);
                })
                .toList();
    }

    private static boolean coveredByEsiEarlierInPeriod(List<HrPayslip> earlier, HrPayrollRun run) {
        LocalDate periodStart = IndianPayrollCalculator.esiPeriodStart(run.getPayrollMonth(), run.getPayrollYear());
        return earlier.stream().anyMatch(p -> !periodOf(p.getPayrollRun()).isBefore(periodStart)
                && (IndianPayrollCalculator.nz(p.getEsiEmployee()).signum() > 0
                    || IndianPayrollCalculator.nz(p.getEsiEmployer()).signum() > 0));
    }

    /** Slab professional tax for the employee's work state (or the organisation's), or null if none is configured. */
    private BigDecimal slabProfessionalTax(HrEmployee emp, BigDecimal gross, int month, LocalDate onDate) {
        if (ptSlabRepository == null) {
            return null;
        }
        String state = emp.getWorkStateCode();
        if ((state == null || state.isBlank()) && emp.getOrganization() != null) {
            state = emp.getOrganization().getPayrollStateCode();
        }
        if (state == null || state.isBlank()) {
            return null;
        }
        List<HrProfessionalTaxSlab> slabs = ptSlabRepository
                .findByStateCodeAndIsActiveTrueAndEffectiveFromLessThanEqual(state.trim().toUpperCase(), onDate);
        return IndianPayrollCalculator.professionalTax(slabs, emp.getGender(), gross, month);
    }

    /**
     * TDS for this month from a projection of the whole financial year: what was paid in earlier months,
     * this month, and the contracted salary for the months left. Returns null when no tax tables exist
     * for the year and regime.
     */
    private IndianPayrollCalculator.TaxProjection projectTds(
            HrEmployee emp, HrSalaryStructure structure, HrPayrollRun run, String regime,
            BigDecimal gross, BigDecimal pfEmp, BigDecimal pt, BigDecimal contractedGross,
            boolean restrictPf, List<HrPayslip> earlier) {
        if (taxSlabRepository == null || taxRuleRepository == null) {
            return null;
        }
        String fy = IndianPayrollCalculator.financialYear(run.getPayrollMonth(), run.getPayrollYear());
        HrIncomeTaxRule rule = taxRuleRepository.findByFinancialYearAndRegime(fy, regime).orElse(null);
        List<HrIncomeTaxSlab> slabs = taxSlabRepository.findByFinancialYearAndRegimeOrderByLowerLimitAsc(fy, regime);
        if (rule == null || slabs == null || slabs.isEmpty()) {
            return null;
        }
        int remaining = IndianPayrollCalculator.remainingMonthsInFinancialYear(run.getPayrollMonth());
        BigDecimal later = BigDecimal.valueOf(remaining - 1L);
        BigDecimal fullMonthPf = IndianPayrollCalculator.pf(structure.getBasicMonthly(), structure.getDaMonthly(),
                !Boolean.FALSE.equals(emp.getPfApplicable()), restrictPf, rates).employee();

        BigDecimal ytdGross = BigDecimal.ZERO, ytdPf = BigDecimal.ZERO, ytdPt = BigDecimal.ZERO, ytdTds = BigDecimal.ZERO;
        for (HrPayslip p : earlier) {
            ytdGross = ytdGross.add(IndianPayrollCalculator.nz(p.getGrossSalary()));
            ytdPf = ytdPf.add(IndianPayrollCalculator.nz(p.getPfEmployee()));
            ytdPt = ytdPt.add(IndianPayrollCalculator.nz(p.getProfessionalTax()));
            ytdTds = ytdTds.add(IndianPayrollCalculator.nz(p.getTds()));
        }
        BigDecimal projectedGross = ytdGross.add(gross).add(contractedGross.multiply(later));
        BigDecimal projectedPf = ytdPf.add(pfEmp).add(fullMonthPf.multiply(later));
        BigDecimal projectedPt = ytdPt.add(pt).add(pt.multiply(later));
        HrTaxDeclaration declaration = taxDeclarationRepository == null ? null
                : taxDeclarationRepository.findByEmployeeIdAndFinancialYear(emp.getId(), fy).orElse(null);
        return IndianPayrollCalculator.projectTds(regime, projectedGross, projectedPf, projectedPt,
                declaration, slabs, rule, ytdTds, remaining);
    }

    private Set<LocalDate> loadMandatoryHolidays(Long orgId, LocalDate from, LocalDate to) {
        if (holidayRepository == null) {
            return Set.of();
        }
        Set<LocalDate> holidays = new HashSet<>();
        for (HrHoliday holiday : holidayRepository.findByOrganizationIdAndHolidayDateBetween(orgId, from, to)) {
            if (!Boolean.TRUE.equals(holiday.getIsOptional()) && holiday.getHolidayDate() != null) {
                holidays.add(holiday.getHolidayDate());
            }
        }
        return holidays;
    }

    private int countWorkingDays(LocalDate from, LocalDate to, Set<LocalDate> mandatoryHolidays) {
        if (from.isAfter(to)) {
            return 0;
        }
        return (int) from.datesUntil(to.plusDays(1))
                .filter(d -> d.getDayOfWeek() != DayOfWeek.SATURDAY
                        && d.getDayOfWeek() != DayOfWeek.SUNDAY
                        && !mandatoryHolidays.contains(d))
                .count();
    }

    private BigDecimal computePaidDayCredits(
            Long orgId, Long employeeId, LocalDate from, LocalDate to, Set<LocalDate> mandatoryHolidays) {
        Map<LocalDate, BigDecimal> credits = new HashMap<>();
        List<HrAttendance> attendances = attendanceRepository.findByEmployeeIdAndAttendanceDateBetween(employeeId, from, to);
        for (HrAttendance att : attendances) {
            AttendanceStatus status = att.getAttendanceStatus();
            if (status == null || att.getAttendanceDate() == null) {
                continue;
            }
            if (status == AttendanceStatus.ABSENT
                    || status == AttendanceStatus.WEEK_OFF
                    || status == AttendanceStatus.HOLIDAY
                    || status == AttendanceStatus.NOT_MARKED) {
                continue;
            }
            if (status == AttendanceStatus.ON_LEAVE && leaveRequestRepository != null) {
                continue; // Approved paid leaves are credited explicitly from leave policy below
            }
            BigDecimal credit = status == AttendanceStatus.HALF_DAY ? new BigDecimal("0.5") : BigDecimal.ONE;
            credits.merge(att.getAttendanceDate(), credit, BigDecimal::max);
        }

        if (leaveRequestRepository != null) {
            List<HrLeaveRequest> approvedLeaves = leaveRequestRepository
                    .findByEmployeeIdAndOrganizationIdAndApprovalStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual(
                            employeeId, orgId, LeaveApprovalStatus.APPROVED, to, from);
            for (HrLeaveRequest lr : approvedLeaves) {
                if (lr.getLeaveType() == null || !Boolean.TRUE.equals(lr.getLeaveType().getIsPaid())) {
                    continue;
                }
                LocalDate start = lr.getFromDate().isAfter(from) ? lr.getFromDate() : from;
                LocalDate end = lr.getToDate().isBefore(to) ? lr.getToDate() : to;
                BigDecimal credit = Boolean.TRUE.equals(lr.getIsHalfDay()) ? new BigDecimal("0.5") : BigDecimal.ONE;
                start.datesUntil(end.plusDays(1))
                        .filter(d -> d.getDayOfWeek() != DayOfWeek.SATURDAY
                                && d.getDayOfWeek() != DayOfWeek.SUNDAY
                                && !mandatoryHolidays.contains(d))
                        .forEach(d -> credits.merge(d, credit, BigDecimal::max));
            }
        }

        return credits.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal collectApprovedReimbursements(Long orgId, Long employeeId, LocalDate periodEnd, Long runId) {
        if (expenseClaimRepository == null) {
            return BigDecimal.ZERO;
        }
        List<HrExpenseClaim> claims = expenseClaimRepository
                .findByEmployeeIdAndOrganizationIdAndStatusAndReimbursedInPayrollIdIsNull(
                        employeeId, orgId, "APPROVED");
        BigDecimal total = BigDecimal.ZERO;
        for (HrExpenseClaim claim : claims) {
            if (claim.getClaimDate() != null && claim.getClaimDate().isAfter(periodEnd)) {
                continue;
            }
            BigDecimal amount = claim.getApprovedAmount() != null ? claim.getApprovedAmount() : claim.getTotalAmount();
            if (amount != null && amount.compareTo(BigDecimal.ZERO) > 0) {
                total = total.add(amount);
                claim.setReimbursedInPayrollId(runId);
                expenseClaimRepository.save(claim);
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional
    public HrPayrollRun approvePayroll(Long orgId, Long runId, Long approvedBy) {
        HrPayrollRun run = payrollRunRepository.findById(runId)
            .orElseThrow(() -> new EntityNotFoundException("Payroll run not found"));
        if (!run.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        if (!"PROCESSED".equals(run.getStatus())) throw new IllegalStateException("Only PROCESSED runs can be approved");
        boolean sameAsProcessor = approvedBy != null && Objects.equals(run.getProcessedBy(), approvedBy);
        if (sameAsProcessor) {
            if (otherHrApproverExists(orgId, approvedBy)) {
                throw new AccessDeniedException(
                        "You processed this payroll, so another HR admin or HR manager must approve it");
            }
            // One-person businesses: allowed, but recorded so it shows on the run.
            run.setSelfApproved(true);
        }
        run.setStatus("APPROVED");
        run.setApprovedBy(approvedBy);
        run.setApprovedAt(LocalDateTime.now());
        HrPayrollRun saved = payrollRunRepository.save(run);
        postToSocietyLedger(run, false);
        return saved;
    }

    /**
     * Whether someone other than {@code employeeId} who still works here is an HR admin or HR manager.
     * Unknown (no role repository) counts as yes, so the rule is strict by default.
     */
    private boolean otherHrApproverExists(Long orgId, Long employeeId) {
        if (roleRepository == null) return true;
        return roleRepository.findByOrganizationIdAndIsActiveTrue(orgId).stream()
                .filter(r -> r.getRole() == com.manacommunity.api.hrm.enums.HrmRole.HR_ADMIN
                        || r.getRole() == com.manacommunity.api.hrm.enums.HrmRole.HR_MANAGER)
                .map(HrEmployeeRole::getEmployee)
                .filter(Objects::nonNull)
                .anyMatch(e -> e.getEmploymentStatus().isWorking() && !Objects.equals(e.getId(), employeeId));
    }

    /** The society whose books this organisation's payroll belongs in, or null if it isn't the society's own staff. */
    private Long societyCommunityId(Long orgId) {
        if (organizationRepository == null) return null;
        return organizationRepository.findById(orgId)
                .filter(o -> o.getOrganizationType() == com.manacommunity.api.hrm.enums.HrOrganizationType.APARTMENT_ASSOCIATION)
                .map(HrOrganization::getCommunityId)
                .orElse(null);
    }

    /**
     * Posts the run to the society's ledger: the accrual when approved, the payment when paid out. Only an
     * apartment association's own staff payroll belongs in the society's books; a salon or shop in the
     * society keeps its own. Posting runs after commit and is idempotent per run.
     */
    private void postToSocietyLedger(HrPayrollRun run, boolean payment) {
        Long communityId = societyCommunityId(run.getOrganizationId());
        if (eventPublisher == null || communityId == null) {
            return;
        }
        com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PayrollAmounts amounts = totals(run.getId());
        if (amounts.salaryCost().signum() <= 0) {
            return;
        }
        String period = HrNotices.period(run.getPayrollMonth(), run.getPayrollYear());
        LocalDate periodEnd = LocalDate.of(run.getPayrollYear(), run.getPayrollMonth(), 1).plusMonths(1).minusDays(1);
        eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                        .communityId(communityId)
                        .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.PAYROLL)
                        .sourceDocumentType(payment ? PAYMENT_DOC : ACCRUAL_DOC)
                        .sourceDocumentId(run.getId())
                        .postingType(payment
                                ? com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.PAYROLL_PAID
                                : com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.PAYROLL_ACCRUED)
                        .baseAmount(payment ? amounts.netPay() : amounts.salaryCost())
                        .payroll(amounts)
                        .entryDate(payment ? LocalDate.now() : periodEnd)
                        .narration((payment ? "Salaries paid for " : "Payroll for ") + period)
                        .build()));
    }

    /** Totals of a run's payslips. */
    com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PayrollAmounts totals(Long runId) {
        BigDecimal gross = BigDecimal.ZERO, pfEmr = BigDecimal.ZERO, esiEmr = BigDecimal.ZERO, pf = BigDecimal.ZERO,
                esi = BigDecimal.ZERO, pt = BigDecimal.ZERO, tds = BigDecimal.ZERO, net = BigDecimal.ZERO, reimb = BigDecimal.ZERO;
        for (HrPayslip p : payslipRepository.findByPayrollRunId(runId)) {
            gross = gross.add(IndianPayrollCalculator.nz(p.getGrossSalary()));
            pfEmr = pfEmr.add(IndianPayrollCalculator.nz(p.getPfEmployer()));
            esiEmr = esiEmr.add(IndianPayrollCalculator.nz(p.getEsiEmployer()));
            pf = pf.add(IndianPayrollCalculator.nz(p.getPfEmployee()));
            esi = esi.add(IndianPayrollCalculator.nz(p.getEsiEmployee()));
            pt = pt.add(IndianPayrollCalculator.nz(p.getProfessionalTax()));
            tds = tds.add(IndianPayrollCalculator.nz(p.getTds()));
            net = net.add(IndianPayrollCalculator.nz(p.getNetSalary()));
            reimb = reimb.add(IndianPayrollCalculator.nz(p.getReimbursementsPaid()));
        }
        return new com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PayrollAmounts(
                gross, pfEmr, esiEmr, pf, esi, pt, tds, net, reimb);
    }

    @Transactional
    public void publishPayslips(Long orgId, Long runId) {
        HrPayrollRun run = payrollRunRepository.findById(runId)
            .orElseThrow(() -> new EntityNotFoundException("Payroll run not found"));
        if (!run.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        if (!"APPROVED".equals(run.getStatus())) throw new IllegalStateException("Run must be APPROVED before publishing");
        LocalDateTime now = LocalDateTime.now();
        String period = HrNotices.period(run.getPayrollMonth(), run.getPayrollYear());
        for (HrPayslip ps : payslipRepository.findByPayrollRunId(runId)) {
            ps.setIsPublished(true);
            ps.setPublishedAt(now);
            payslipRepository.save(ps);
            if (notifier != null) {
                notifier.notify(ps.getEmployee(), HrNotifier.Kind.HR_PAYSLIP, "Payslip for " + period,
                        "Your payslip for " + period + " is ready. Net pay " + HrNotices.rupees(ps.getNetSalary()) + ".", ps.getId());
            }
        }
        if (expenseClaimRepository != null) {
            for (HrExpenseClaim claim : expenseClaimRepository.findByReimbursedInPayrollId(runId)) {
                claim.setStatus("REIMBURSED");
                expenseClaimRepository.save(claim);
            }
        }
        run.setStatus("PAID");
        payrollRunRepository.save(run);
        postToSocietyLedger(run, true);
    }

    public List<HrPayrollRun> getRuns(Long orgId) {
        List<HrPayrollRun> runs = payrollRunRepository.findByOrganizationIdOrderByPayrollYearDescPayrollMonthDesc(orgId);
        boolean society = societyCommunityId(orgId) != null;
        for (HrPayrollRun r : runs) {
            if (!society) {
                r.setLedgerStatus("NOT_APPLICABLE");
            } else if (!"APPROVED".equals(r.getStatus()) && !"PAID".equals(r.getStatus())) {
                r.setLedgerStatus("WAITING");
            } else if (journalEntryRepository == null) {
                r.setLedgerStatus("PENDING");
            } else {
                boolean posted = journalEntryRepository.findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(
                        com.manacommunity.api.cfbos.shared.enums.SourceModule.PAYROLL, ACCRUAL_DOC, r.getId()).isPresent();
                r.setLedgerStatus(posted ? "POSTED" : "PENDING");
            }
        }
        return runs;
    }

    public List<HrPayslip> getPayslips(Long runId) {
        return payslipRepository.findByPayrollRunId(runId);
    }

    public List<HrPayslip> getPayslips(Long orgId, Long runId) {
        HrPayrollRun run = payrollRunRepository.findById(runId)
                .orElseThrow(() -> new EntityNotFoundException("Payroll run not found"));
        if (!Objects.equals(run.getOrganizationId(), orgId)) {
            throw new AccessDeniedException("Payroll run does not belong to this organization");
        }
        return payslipRepository.findByPayrollRunId(runId);
    }

    public List<HrPayslip> getMyPayslips(Long employeeId) {
        return payslipRepository.findByEmployeeIdAndIsPublishedTrue(employeeId);
    }

    @Transactional
    public HrSalaryStructure setSalaryStructure(Long orgId, Long employeeId, HrSalaryStructure structure, Long createdBy) {
        HrEmployee emp = employeeRepository.findByIdAndOrganizationId(employeeId, orgId)
            .orElseThrow(() -> new EntityNotFoundException("Employee not found in this organization"));
        structure.setId(null);
        structure.setOrganizationId(orgId);
        structure.setEmployee(emp);
        structure.setCreatedBy(createdBy);
        return salaryStructureRepository.save(structure);
    }

    public List<HrSalaryStructure> getSalaryHistory(Long employeeId) {
        return salaryStructureRepository.findByEmployeeIdOrderByEffectiveFromDesc(employeeId);
    }

    public List<HrSalaryStructure> getSalaryHistory(Long orgId, Long employeeId) {
        employeeRepository.findByIdAndOrganizationId(employeeId, orgId)
            .orElseThrow(() -> new EntityNotFoundException("Employee not found in this organization"));
        return salaryStructureRepository.findByEmployeeIdOrderByEffectiveFromDesc(employeeId);
    }

    public List<HrSalaryComponent> getComponents(Long orgId) {
        return componentRepository.findByOrganizationIdAndIsActiveTrueOrderBySequenceOrder(orgId);
    }

    @Transactional
    public HrSalaryComponent saveComponent(Long orgId, HrSalaryComponent component) {
        if (component.getId() != null && componentRepository.findById(component.getId())
                .filter(existing -> orgId.equals(existing.getOrganizationId())).isEmpty()) {
            throw new IllegalArgumentException("Salary component not found");
        }
        component.setOrganizationId(orgId);
        return componentRepository.save(component);
    }

    private BigDecimal prorate(BigDecimal amount, BigDecimal ratio) {
        if (amount == null) {
            return BigDecimal.ZERO;
        }
        return amount.multiply(ratio).setScale(2, RoundingMode.HALF_UP);
    }
}
