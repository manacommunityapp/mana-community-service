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

    private static final BigDecimal PF_RATE = new BigDecimal("0.12");
    private static final BigDecimal PF_CAP = new BigDecimal("1800.00");
    private static final BigDecimal ESI_THRESHOLD = new BigDecimal("21000.00");
    private static final BigDecimal ESI_EMP_RATE = new BigDecimal("0.0075");
    private static final BigDecimal ESI_EMR_RATE = new BigDecimal("0.0325");

    private final HrPayrollRunRepository payrollRunRepository;
    private final HrPayslipRepository payslipRepository;
    private final HrSalaryStructureRepository salaryStructureRepository;
    private final HrSalaryComponentRepository componentRepository;
    private final HrEmployeeRepository employeeRepository;
    private final HrAttendanceRepository attendanceRepository;
    private final HrHolidayRepository holidayRepository;
    private final HrLeaveRequestRepository leaveRequestRepository;
    private final HrExpenseClaimRepository expenseClaimRepository;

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
            @Autowired(required = false) HrExpenseClaimRepository expenseClaimRepository) {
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

            // India-statutory deductions — rates subject to regulatory validation before production use
            BigDecimal pfEmp = basic.multiply(PF_RATE).setScale(2, RoundingMode.HALF_UP).min(PF_CAP);
            BigDecimal pfEmr = basic.multiply(PF_RATE).setScale(2, RoundingMode.HALF_UP).min(PF_CAP);
            BigDecimal esiEmp = gross.compareTo(ESI_THRESHOLD) <= 0
                ? gross.multiply(ESI_EMP_RATE).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            BigDecimal esiEmr = gross.compareTo(ESI_THRESHOLD) <= 0
                ? gross.multiply(ESI_EMR_RATE).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            BigDecimal pt = (gross.compareTo(BigDecimal.ZERO) > 0 && structure.getProfessionalTaxMonthly() != null)
                ? structure.getProfessionalTaxMonthly().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            BigDecimal tds = prorate(structure.getTdsMonthly(), ratio);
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
        run.setStatus("APPROVED");
        run.setApprovedBy(approvedBy);
        run.setApprovedAt(LocalDateTime.now());
        return payrollRunRepository.save(run);
    }

    @Transactional
    public void publishPayslips(Long orgId, Long runId) {
        HrPayrollRun run = payrollRunRepository.findById(runId)
            .orElseThrow(() -> new EntityNotFoundException("Payroll run not found"));
        if (!run.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        if (!"APPROVED".equals(run.getStatus())) throw new IllegalStateException("Run must be APPROVED before publishing");
        LocalDateTime now = LocalDateTime.now();
        for (HrPayslip ps : payslipRepository.findByPayrollRunId(runId)) {
            ps.setIsPublished(true);
            ps.setPublishedAt(now);
            payslipRepository.save(ps);
        }
        if (expenseClaimRepository != null) {
            for (HrExpenseClaim claim : expenseClaimRepository.findByReimbursedInPayrollId(runId)) {
                claim.setStatus("REIMBURSED");
                expenseClaimRepository.save(claim);
            }
        }
        run.setStatus("PAID");
        payrollRunRepository.save(run);
    }

    public List<HrPayrollRun> getRuns(Long orgId) {
        return payrollRunRepository.findByOrganizationIdOrderByPayrollYearDescPayrollMonthDesc(orgId);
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
        HrEmployee emp = employeeRepository.findById(employeeId)
            .orElseThrow(() -> new EntityNotFoundException("Employee not found"));
        structure.setOrganizationId(orgId);
        structure.setEmployee(emp);
        structure.setCreatedBy(createdBy);
        return salaryStructureRepository.save(structure);
    }

    public List<HrSalaryStructure> getSalaryHistory(Long employeeId) {
        return salaryStructureRepository.findByEmployeeIdOrderByEffectiveFromDesc(employeeId);
    }

    public List<HrSalaryComponent> getComponents(Long orgId) {
        return componentRepository.findByOrganizationIdAndIsActiveTrueOrderBySequenceOrder(orgId);
    }

    @Transactional
    public HrSalaryComponent saveComponent(Long orgId, HrSalaryComponent component) {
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
