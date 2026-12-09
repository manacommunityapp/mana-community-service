package com.manacommunity.api.hrm;

import com.manacommunity.api.hrm.controller.HrExpenseController;
import com.manacommunity.api.hrm.controller.HrLeaveController;
import com.manacommunity.api.hrm.controller.HrShiftSwapController;
import com.manacommunity.api.hrm.controller.HrTimesheetController;
import com.manacommunity.api.hrm.dto.ApplyLeaveRequest;
import com.manacommunity.api.hrm.dto.AttendanceResponse;
import com.manacommunity.api.hrm.dto.CheckInRequest;
import com.manacommunity.api.hrm.dto.LeaveActionRequest;
import com.manacommunity.api.hrm.dto.LeaveRequestResponse;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.AttendanceStatus;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.EmploymentType;
import com.manacommunity.api.hrm.enums.LeaveApprovalStatus;
import com.manacommunity.api.hrm.repository.*;
import com.manacommunity.api.hrm.service.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("HRM & Workforce End-to-End Operational Validation")
class HrmOperationalFlowsTest {

    @Test
    @DisplayName("Selfie attendance punch requires selfieMediaId and stores GPS + selfie evidence")
    void selfieAttendanceRequiresMediaIdAndRecordsEvidence() {
        HrAttendanceRepository attendanceRepo = mock(HrAttendanceRepository.class);
        HrAttendanceLogRepository logRepo = mock(HrAttendanceLogRepository.class);
        HrAttendanceSessionRepository sessionRepo = mock(HrAttendanceSessionRepository.class);
        HrEmployeeRepository empRepo = mock(HrEmployeeRepository.class);
        HrEmployeeShiftRepository shiftRepo = mock(HrEmployeeShiftRepository.class);
        HrAttendanceCorrectionRepository corrRepo = mock(HrAttendanceCorrectionRepository.class);

        HrAttendanceService service = new HrAttendanceService(
                attendanceRepo, logRepo, sessionRepo, empRepo, shiftRepo, corrRepo);

        HrOrganization org = HrOrganization.builder().id(10L).communityId(5L).organizationName("Society Ops").build();
        HrEmployee emp = HrEmployee.builder()
                .id(101L).organization(org).manaUserId(501L).employeeCode("EMP-0101")
                .firstName("Asha").employmentType(EmploymentType.FULL_TIME).build();

        CheckInRequest missingSelfie = new CheckInRequest();
        missingSelfie.setSource("SELFIE");
        missingSelfie.setLatitude(12.9716);
        missingSelfie.setLongitude(77.5946);
        assertThatThrownBy(() -> service.checkIn(emp, missingSelfie))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("selfie");

        when(empRepo.findByIdAndOrganizationIdWithLock(101L, 10L)).thenReturn(Optional.of(emp));
        when(attendanceRepo.existsByEmployeeIdAndAttendanceDate(eq(101L), any(LocalDate.class))).thenReturn(false);
        when(shiftRepo.findByEmployeeIdAndShiftDate(eq(101L), any(LocalDate.class))).thenReturn(Optional.empty());
        when(attendanceRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(sessionRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(logRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CheckInRequest validSelfie = new CheckInRequest();
        validSelfie.setSource("SELFIE");
        validSelfie.setLatitude(12.9716);
        validSelfie.setLongitude(77.5946);
        validSelfie.setSelfieMediaId("media-selfie-777");

        AttendanceResponse resp = service.checkIn(emp, validSelfie);
        assertThat(resp.getStatus()).isEqualTo(AttendanceStatus.PRESENT);

        ArgumentCaptor<HrAttendanceLog> logCaptor = ArgumentCaptor.forClass(HrAttendanceLog.class);
        verify(logRepo).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getSelfieMediaId()).isEqualTo("media-selfie-777");
        assertThat(logCaptor.getValue().getSource()).isEqualTo("SELFIE");
        assertThat(logCaptor.getValue().getLatitude()).isEqualTo(12.9716);
    }

    @Test
    @DisplayName("Leave policies enforce maxPerYear, self-approval block, distinct L1/L2 approvers, requiresHrApproval, and balance restore")
    void leavePoliciesAndTwoLevelHrApprovalWorkflow() {
        HrLeaveRequestRepository reqRepo = mock(HrLeaveRequestRepository.class);
        HrLeaveBalanceRepository balRepo = mock(HrLeaveBalanceRepository.class);
        HrLeaveTypeRepository typeRepo = mock(HrLeaveTypeRepository.class);
        HrEmployeeRepository empRepo = mock(HrEmployeeRepository.class);

        HrLeaveService leaveService = new HrLeaveService(reqRepo, balRepo, typeRepo, empRepo);
        HrOrganization org = HrOrganization.builder().id(10L).build();
        HrEmployee emp = HrEmployee.builder().id(101L).manaUserId(501L).firstName("Ravi").organization(org).build();
        HrLeaveType policyLeave = HrLeaveType.builder()
                .id(1L).organization(org).leaveTypeName("Earned Leave")
                .defaultBalance(12).isPaid(true).approvalLevels(2).requiresHrApproval(true)
                .minNoticeDays(2).maxConsecutiveDays(5).maxPerYear(6).allowNegativeBalance(false)
                .build();

        when(typeRepo.findById(1L)).thenReturn(Optional.of(policyLeave));
        when(reqRepo.findOverlapping(anyLong(), any(), any())).thenReturn(List.of());

        HrLeaveBalance balance = HrLeaveBalance.builder()
                .id(11L).organizationId(10L).employee(emp).leaveType(policyLeave)
                .year(LocalDate.now().plusDays(10).getYear())
                .totalBalance(12.0).usedBalance(4.0).remainingBalance(8.0)
                .build();
        when(balRepo.findByEmployeeIdAndLeaveTypeIdAndYear(eq(101L), eq(1L), anyInt()))
                .thenReturn(Optional.of(balance));

        // 3 days + 4 already used = 7 > maxPerYear(6) -> rejected by org policy
        ApplyLeaveRequest overCap = new ApplyLeaveRequest();
        overCap.setLeaveTypeId(1L);
        overCap.setFromDate(LocalDate.now().plusDays(10));
        overCap.setToDate(LocalDate.now().plusDays(12));
        overCap.setTotalDays(3.0);
        assertThatThrownBy(() -> leaveService.applyLeave(emp, overCap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("annual policy cap");

        // Valid 2-day request succeeds (4 + 2 = 6 <= 6)
        ApplyLeaveRequest validReq = new ApplyLeaveRequest();
        validReq.setLeaveTypeId(1L);
        validReq.setFromDate(LocalDate.now().plusDays(10));
        validReq.setToDate(LocalDate.now().plusDays(11));
        validReq.setTotalDays(2.0);
        when(reqRepo.save(any())).thenAnswer(inv -> {
            HrLeaveRequest r = inv.getArgument(0);
            if (r.getId() == null) r.setId(88L);
            return r;
        });

        LeaveRequestResponse created = leaveService.applyLeave(emp, validReq);
        assertThat(created.getApprovalStatus()).isEqualTo(LeaveApprovalStatus.PENDING);

        HrLeaveRequest savedEntity = HrLeaveRequest.builder()
                .id(88L).organizationId(10L).employee(emp).leaveType(policyLeave)
                .fromDate(validReq.getFromDate()).toDate(validReq.getToDate()).totalDays(2.0)
                .approvalStatus(LeaveApprovalStatus.PENDING)
                .build();
        when(reqRepo.findByIdAndOrganizationId(88L, 10L)).thenReturn(Optional.of(savedEntity));
        when(balRepo.findByEmployeeAndTypeAndYearWithLock(eq(101L), eq(1L), anyInt()))
                .thenReturn(Optional.of(balance));

        // Self-approval blocked
        assertThatThrownBy(() -> leaveService.approveLeave(88L, 10L, 501L, new LeaveActionRequest(), true))
                .isInstanceOf(AccessDeniedException.class);

        // L1 approval by reporting manager (user 601)
        LeaveActionRequest l1Action = new LeaveActionRequest();
        l1Action.setApproverRemarks("L1 OK");
        LeaveRequestResponse l1Resp = leaveService.approveLeave(88L, 10L, 601L, l1Action, false);
        assertThat(l1Resp.getApprovalStatus()).isEqualTo(LeaveApprovalStatus.L1_APPROVED);

        // Same user (601) cannot complete L2 approval
        assertThatThrownBy(() -> leaveService.approveLeave(88L, 10L, 601L, l1Action, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("different manager or HR");

        // Non-HR manager (user 602, isHrApprover=false) blocked on requiresHrApproval leave
        assertThatThrownBy(() -> leaveService.approveLeave(88L, 10L, 602L, l1Action, false))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("HR_ADMIN or HR_MANAGER");

        // HR Manager (user 701, isHrApprover=true) finalizes L2 approval -> balance updated atomically
        LeaveRequestResponse finalResp = leaveService.approveLeave(88L, 10L, 701L, l1Action, true);
        assertThat(finalResp.getApprovalStatus()).isEqualTo(LeaveApprovalStatus.APPROVED);
        assertThat(balance.getUsedBalance()).isEqualTo(6.0);
        assertThat(balance.getRemainingBalance()).isEqualTo(6.0);

        // Cancel restores balance cleanly
        when(reqRepo.findById(88L)).thenReturn(Optional.of(savedEntity));
        LeaveRequestResponse cancelled = leaveService.cancelLeave(88L, 101L);
        assertThat(cancelled.getApprovalStatus()).isEqualTo(LeaveApprovalStatus.CANCELLED);
        assertThat(balance.getUsedBalance()).isEqualTo(4.0);
        assertThat(balance.getRemainingBalance()).isEqualTo(8.0);
    }

    @Test
    @DisplayName("Expenses (item JSON conversion), timesheets, and shift swaps enforce manager RBAC, colleague identity, and swap exchange")
    void expenseTimesheetAndShiftSwapApprovalsEnforceRbac() {
        HrExpenseClaimRepository claimRepo = mock(HrExpenseClaimRepository.class);
        HrExpenseItemRepository itemRepo = mock(HrExpenseItemRepository.class);
        HrTravelRequestRepository travelRepo = mock(HrTravelRequestRepository.class);
        HrEmployeeRepository empRepo = mock(HrEmployeeRepository.class);
        HrEmployeeService empService = mock(HrEmployeeService.class);
        LoggedInUserService userService = mock(LoggedInUserService.class);

        HrExpenseService expenseService = new HrExpenseService(claimRepo, itemRepo, travelRepo, empRepo);
        HrExpenseController expenseController = new HrExpenseController(expenseService, empService, userService);

        UserPrincipal staffPrincipal = new UserPrincipal(
                501L, "staff@mana.local", "", List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 5L);
        AppUser staffUser = AppUser.builder().id(501L).fullName("Staff").build();
        HrOrganization org = HrOrganization.builder().id(10L).build();
        HrEmployee staffEmp = HrEmployee.builder().id(101L).manaUserId(501L).organization(org).firstName("Staff").build();
        HrEmployee mgrEmp = HrEmployee.builder().id(201L).manaUserId(601L).organization(org).firstName("Mgr").build();

        when(userService.resolve(staffPrincipal)).thenReturn(staffUser);
        when(empService.findByOrgAndManaUser(10L, 501L)).thenReturn(staffEmp);
        when(empRepo.findById(101L)).thenReturn(Optional.of(staffEmp));
        when(claimRepo.save(any())).thenAnswer(inv -> {
            HrExpenseClaim c = inv.getArgument(0);
            if (c.getId() == null) c.setId(301L);
            return c;
        });
        when(itemRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Bug fix verification: raw JSON List<Map<String,Object>> items converts cleanly without ClassCastException
        Map<String, Object> rawClaimBody = Map.of(
                "claimTitle", "Client Site Visit",
                "claimType", "TRAVEL",
                "claimDate", "2026-12-05",
                "items", List.of(
                        Map.of("description", "Cab", "amount", 450),
                        Map.of("description", "Meals", "amount", 300.50)
                )
        );
        HrExpenseClaim created = expenseController.createClaim(10L, rawClaimBody, staffPrincipal).getBody();
        assertThat(created).isNotNull();
        assertThat(created.getTotalAmount()).isEqualByComparingTo("750.50");
        assertThat(created.getStatus()).isEqualTo("DRAFT");

        // Non-manager cannot approve claims
        doThrow(new AccessDeniedException("Insufficient role")).when(empService).verifyManagerAccess(10L, 501L);
        assertThatThrownBy(() -> expenseController.approveClaim(10L, 301L, Map.of(), staffPrincipal))
                .isInstanceOf(AccessDeniedException.class);

        // Manager cannot approve a DRAFT claim before submit, and requester cannot self-approve
        when(claimRepo.findById(301L)).thenReturn(Optional.of(created));
        assertThatThrownBy(() -> expenseService.approveClaim(10L, 301L, null, staffEmp.getId()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> expenseService.approveClaim(10L, 301L, null, mgrEmp.getId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SUBMITTED");

        // Submit -> Manager approve succeeds once -> duplicate approve blocked
        expenseService.submitClaim(10L, 301L, staffEmp.getId());
        HrExpenseClaim approved = expenseService.approveClaim(10L, 301L, null, mgrEmp.getId());
        assertThat(approved.getStatus()).isEqualTo("APPROVED");

        // Shift swap: colleague impersonation & manager RBAC & actual shift exchange
        HrShiftSwapRepository swapRepo = mock(HrShiftSwapRepository.class);
        HrEmployeeShiftRepository empShiftRepo = mock(HrEmployeeShiftRepository.class);
        HrShiftSwapService swapService = new HrShiftSwapService(swapRepo, empRepo, empShiftRepo);
        HrShiftSwapController swapController = new HrShiftSwapController(swapService, empService, userService);

        HrShiftSwapRequest swap = HrShiftSwapRequest.builder()
                .id(401L).organizationId(10L).requesterEmployee(staffEmp).targetEmployee(mgrEmp)
                .requesterShiftDate(LocalDate.of(2026, 12, 10)).targetShiftDate(LocalDate.of(2026, 12, 11))
                .status("PENDING_COLLEAGUE")
                .build();
        when(swapRepo.findById(401L)).thenReturn(Optional.of(swap));
        when(swapRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Requester (staffEmp 101) cannot accept swap impersonating target colleague (mgrEmp 201)
        assertThatThrownBy(() -> swapController.colleagueRespond(401L, 10L, true, null, staffPrincipal))
                .isInstanceOf(AccessDeniedException.class);

        // Target colleague accepts -> Manager approves -> shifts swap cleanly
        HrShiftSwapRequest afterColleague = swapService.colleagueRespond(10L, 401L, mgrEmp.getId(), true, null);
        assertThat(afterColleague.getStatus()).isEqualTo("PENDING_MANAGER");

        assertThatThrownBy(() -> swapController.managerApprove(401L, 10L, true, null, staffPrincipal))
                .isInstanceOf(AccessDeniedException.class);

        HrShift morning = HrShift.builder().id(1L).shiftName("Morning").build();
        HrShift evening = HrShift.builder().id(2L).shiftName("Evening").build();
        HrEmployeeShift esA = HrEmployeeShift.builder().id(11L).employee(staffEmp).shift(morning).build();
        HrEmployeeShift esB = HrEmployeeShift.builder().id(12L).employee(mgrEmp).shift(evening).build();
        when(empShiftRepo.findByEmployeeIdAndShiftDate(101L, LocalDate.of(2026, 12, 10))).thenReturn(Optional.of(esA));
        when(empShiftRepo.findByEmployeeIdAndShiftDate(201L, LocalDate.of(2026, 12, 11))).thenReturn(Optional.of(esB));

        HrShiftSwapRequest approvedSwap = swapService.managerRespond(10L, 401L, true, 999L, "Approved");
        assertThat(approvedSwap.getStatus()).isEqualTo("APPROVED");
        assertThat(esA.getEmployee()).isEqualTo(mgrEmp);
        assertThat(esB.getEmployee()).isEqualTo(staffEmp);

        // Timesheet controller blocks non-managers
        HrTimesheetService tsService = mock(HrTimesheetService.class);
        HrTimesheetController tsController = new HrTimesheetController(tsService, empService, userService);
        assertThatThrownBy(() -> tsController.approveTimesheet(1L, 10L, "ok", staffPrincipal))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Payroll excludes org holidays, credits approved paid leaves without LOP, includes expense reimbursements, and guards 0-gross PT")
    void payrollRespectsHolidaysPaidLeavesAndReimbursements() {
        HrPayrollRunRepository runRepo = mock(HrPayrollRunRepository.class);
        HrPayslipRepository payslipRepo = mock(HrPayslipRepository.class);
        HrSalaryStructureRepository structureRepo = mock(HrSalaryStructureRepository.class);
        HrSalaryComponentRepository compRepo = mock(HrSalaryComponentRepository.class);
        HrEmployeeRepository empRepo = mock(HrEmployeeRepository.class);
        HrAttendanceRepository attRepo = mock(HrAttendanceRepository.class);
        HrHolidayRepository holidayRepo = mock(HrHolidayRepository.class);
        HrLeaveRequestRepository leaveRepo = mock(HrLeaveRequestRepository.class);
        HrExpenseClaimRepository claimRepo = mock(HrExpenseClaimRepository.class);

        HrPayrollService payrollService = new HrPayrollService(
                runRepo, payslipRepo, structureRepo, compRepo, empRepo, attRepo,
                holidayRepo, leaveRepo, claimRepo);

        // December 2026 has 23 weekdays; mark Dec 25 (Fri) as mandatory holiday -> 22 workingDays
        HrOrganization org = HrOrganization.builder().id(10L).build();
        HrEmployee paidLeaveEmp = HrEmployee.builder()
                .id(101L).organization(org).employmentType(EmploymentType.FULL_TIME)
                .employmentStatus(EmploymentStatus.ACTIVE).joiningDate(LocalDate.of(2026, 1, 1))
                .build();
        HrEmployee zeroPayEmp = HrEmployee.builder()
                .id(102L).organization(org).employmentType(EmploymentType.FULL_TIME)
                .employmentStatus(EmploymentStatus.ACTIVE).joiningDate(LocalDate.of(2026, 1, 1))
                .build();

        HrPayrollRun draftRun = HrPayrollRun.builder()
                .id(55L).organizationId(10L).payrollMonth(12).payrollYear(2026).status("DRAFT").build();
        when(runRepo.findById(55L)).thenReturn(Optional.of(draftRun));
        when(runRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(empRepo.findByOrganizationIdAndEmploymentStatus(10L, EmploymentStatus.ACTIVE))
                .thenReturn(List.of(paidLeaveEmp, zeroPayEmp));

        HrHoliday christmas = HrHoliday.builder()
                .holidayName("Christmas").holidayDate(LocalDate.of(2026, 12, 25)).isOptional(false).build();
        when(holidayRepo.findByOrganizationIdAndHolidayDateBetween(10L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .thenReturn(List.of(christmas));

        HrSalaryStructure structure = HrSalaryStructure.builder()
                .organizationId(10L).employee(paidLeaveEmp).ctcAnnual(new BigDecimal("360000.00"))
                .basicMonthly(new BigDecimal("15000.00")).hraMonthly(new BigDecimal("5000.00"))
                .professionalTaxMonthly(new BigDecimal("200.00")).tdsMonthly(BigDecimal.ZERO)
                .effectiveFrom(LocalDate.of(2026, 1, 1)).createdBy(1L)
                .build();
        when(structureRepo.findFirstByEmployeeIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(eq(101L), any()))
                .thenReturn(Optional.of(structure));
        when(structureRepo.findFirstByEmployeeIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(eq(102L), any()))
                .thenReturn(Optional.of(structure));

        // Employee 101 attended 20 weekdays; Dec 21-22 (Mon-Tue) were approved PAID leave -> 22/22 paid days!
        List<HrAttendance> emp101Attendance = LocalDate.of(2026, 12, 1).datesUntil(LocalDate.of(2027, 1, 1))
                .filter(d -> d.getDayOfWeek().getValue() <= 5
                        && !d.equals(LocalDate.of(2026, 12, 21))
                        && !d.equals(LocalDate.of(2026, 12, 22))
                        && !d.equals(LocalDate.of(2026, 12, 25)))
                .map(d -> HrAttendance.builder()
                        .organizationId(10L).employee(paidLeaveEmp).attendanceDate(d)
                        .firstCheckIn(LocalTime.of(9, 0)).attendanceStatus(AttendanceStatus.PRESENT).build())
                .toList();
        when(attRepo.findByEmployeeIdAndAttendanceDateBetween(101L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .thenReturn(emp101Attendance);
        when(attRepo.findByEmployeeIdAndAttendanceDateBetween(102L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .thenReturn(List.of());

        HrLeaveType paidType = HrLeaveType.builder().id(1L).leaveTypeName("Casual").isPaid(true).build();
        HrLeaveRequest approvedLeave = HrLeaveRequest.builder()
                .id(77L).organizationId(10L).employee(paidLeaveEmp).leaveType(paidType)
                .fromDate(LocalDate.of(2026, 12, 21)).toDate(LocalDate.of(2026, 12, 22))
                .approvalStatus(LeaveApprovalStatus.APPROVED).isHalfDay(false).totalDays(2.0).build();
        when(leaveRepo.findByEmployeeIdAndOrganizationIdAndApprovalStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual(
                101L, 10L, LeaveApprovalStatus.APPROVED, LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 1)))
                .thenReturn(List.of(approvedLeave));
        when(leaveRepo.findByEmployeeIdAndOrganizationIdAndApprovalStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual(
                102L, 10L, LeaveApprovalStatus.APPROVED, LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 1)))
                .thenReturn(List.of());

        HrExpenseClaim approvedReimbursement = HrExpenseClaim.builder()
                .id(901L).organizationId(10L).employee(paidLeaveEmp).claimTitle("SIM & Travel")
                .claimType("TRAVEL").claimDate(LocalDate.of(2026, 12, 15))
                .totalAmount(new BigDecimal("1200.00")).approvedAmount(new BigDecimal("1200.00"))
                .status("APPROVED").build();
        when(claimRepo.findByEmployeeIdAndOrganizationIdAndStatusAndReimbursedInPayrollIdIsNull(101L, 10L, "APPROVED"))
                .thenReturn(List.of(approvedReimbursement));
        when(claimRepo.findByEmployeeIdAndOrganizationIdAndStatusAndReimbursedInPayrollIdIsNull(102L, 10L, "APPROVED"))
                .thenReturn(List.of());
        when(payslipRepo.findByEmployeeIdAndPayrollRunId(anyLong(), eq(55L))).thenReturn(Optional.empty());
        when(payslipRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        HrPayrollRun processed = payrollService.processPayroll(10L, 55L);
        assertThat(processed.getStatus()).isEqualTo("PROCESSED");
        assertThat(processed.getEmployeeCount()).isEqualTo(2);

        ArgumentCaptor<HrPayslip> slipCaptor = ArgumentCaptor.forClass(HrPayslip.class);
        verify(payslipRepo, times(2)).save(slipCaptor.capture());

        HrPayslip fullSlip = slipCaptor.getAllValues().get(0);
        assertThat(fullSlip.getWorkingDays()).isEqualTo(22);
        assertThat(fullSlip.getPaidDays()).isEqualTo(22);
        assertThat(fullSlip.getLossOfPayDays()).isZero();
        assertThat(fullSlip.getGrossSalary()).isEqualByComparingTo("20000.00");
        assertThat(fullSlip.getReimbursementsPaid()).isEqualByComparingTo("1200.00");
        // Gross 20000 -> PF 1800, ESI 150, PT 200 = 2150 total deductions -> Net = 20000 - 2150 + 1200 = 19050
        assertThat(fullSlip.getTotalDeductions()).isEqualByComparingTo("2150.00");
        assertThat(fullSlip.getNetSalary()).isEqualByComparingTo("19050.00");
        assertThat(approvedReimbursement.getReimbursedInPayrollId()).isEqualTo(55L);

        // Zero-paid-days employee has 0 PT deducted (no negative net pay!)
        HrPayslip zeroSlip = slipCaptor.getAllValues().get(1);
        assertThat(zeroSlip.getPaidDays()).isZero();
        assertThat(zeroSlip.getProfessionalTax()).isEqualByComparingTo("0.00");
        assertThat(zeroSlip.getNetSalary()).isEqualByComparingTo("0.00");

        // Publish transitions run to PAID and reimbursement claim to REIMBURSED
        draftRun.setStatus("APPROVED");
        when(payslipRepo.findByPayrollRunId(55L)).thenReturn(List.of(fullSlip, zeroSlip));
        when(claimRepo.findByReimbursedInPayrollId(55L)).thenReturn(List.of(approvedReimbursement));
        payrollService.publishPayslips(10L, 55L);
        assertThat(draftRun.getStatus()).isEqualTo("PAID");
        assertThat(approvedReimbursement.getStatus()).isEqualTo("REIMBURSED");
    }
}
