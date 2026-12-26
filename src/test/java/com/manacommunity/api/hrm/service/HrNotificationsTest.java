package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.dto.ApplyLeaveRequest;
import com.manacommunity.api.hrm.dto.LeaveActionRequest;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.AttendanceStatus;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.enums.LeaveApprovalStatus;
import com.manacommunity.api.hrm.repository.*;
import com.manacommunity.api.notification.AppPush;
import com.manacommunity.api.service.NotificationManagementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HrNotificationsTest {

    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final HrEmployeeRepository employeeRepo = mock(HrEmployeeRepository.class);
    private final HrEmployeeRoleRepository roleRepo = mock(HrEmployeeRoleRepository.class);
    private final HrNotifier notifier = new HrNotifier(events, employeeRepo, roleRepo);

    private final HrOrganization org = HrOrganization.builder().id(10L).communityId(3L).organizationName("Green Leaf").build();
    private HrEmployee staff;
    private HrEmployee manager;
    private HrEmployee hrAdmin;

    private HrEmployee employee(long id, long userId, String first) {
        return HrEmployee.builder().id(id).manaUserId(userId).firstName(first).lastName("K").organization(org)
                .employmentStatus(EmploymentStatus.ACTIVE).build();
    }

    @BeforeEach
    void setUp() {
        staff = employee(1L, 101L, "Ravi");
        manager = employee(2L, 102L, "Meena");
        hrAdmin = employee(3L, 103L, "Hari");
        staff.setReportingManagerId(2L);
        when(employeeRepo.findByIdAndOrganizationId(2L, 10L)).thenReturn(Optional.of(manager));
        when(roleRepo.findByOrganizationIdAndIsActiveTrue(10L)).thenReturn(List.of(
                HrEmployeeRole.builder().organizationId(10L).employee(hrAdmin).role(HrmRole.HR_ADMIN).isActive(true).build(),
                HrEmployeeRole.builder().organizationId(10L).employee(manager).role(HrmRole.MANAGER).isActive(true).build()));
    }

    private List<HrNotifier.Notice> notices() {
        ArgumentCaptor<Object> cap = ArgumentCaptor.forClass(Object.class);
        verify(events, atLeast(0)).publishEvent(cap.capture());
        return cap.getAllValues().stream().filter(HrNotifier.Notice.class::isInstance).map(HrNotifier.Notice.class::cast).toList();
    }

    // ------------------------------------------------------------ routing and delivery

    @Test
    @DisplayName("Approvers are the reporting manager, else HR admins/managers, never the requester")
    void approverRouting() {
        assertThat(notifier.approversFor(staff, false, null)).containsExactly(manager);
        assertThat(notifier.approversFor(staff, true, null)).containsExactly(hrAdmin);
        assertThat(notifier.approversFor(staff, false, List.of(102L))).containsExactly(hrAdmin);
        assertThat(notifier.approversFor(hrAdmin, false, null)).as("HR admin's own request goes to other HR staff").isEmpty();
    }

    @Test
    @DisplayName("Requests are not sent to a manager or HR admin who has left")
    void approversWhoLeft() {
        manager.setEmploymentStatus(EmploymentStatus.RESIGNED);
        assertThat(notifier.approversFor(staff, false, null)).containsExactly(hrAdmin);
        hrAdmin.setEmploymentStatus(EmploymentStatus.TERMINATED);
        assertThat(notifier.approversFor(staff, false, null)).isEmpty();
    }

    @Test
    @DisplayName("Employees without a linked Mana account get nothing; the same person is told once")
    void notifyGuards() {
        HrEmployee unlinked = employee(9L, 0L, "Nolink");
        unlinked.setManaUserId(null);
        notifier.notify(unlinked, HrNotifier.Kind.HR_PAYSLIP, "t", "b", 1L);
        notifier.notifyAll(List.of(staff, staff, manager), HrNotifier.Kind.HR_PAYSLIP, "t", "b", 1L);
        assertThat(notices()).extracting(HrNotifier.Notice::userId).containsExactly(101L, 102L);
        assertThat(notices().get(0).communityId()).isEqualTo(3L);
    }

    @Test
    @DisplayName("Delivery writes an inbox entry with a fixed route and pushes to the right apps")
    void delivery() {
        NotificationManagementService inbox = mock(NotificationManagementService.class);
        AppPush push = mock(AppPush.class);
        HrNotifier.Delivery delivery = new HrNotifier.Delivery();
        ReflectionTestUtils.setField(delivery, "inbox", inbox);
        ReflectionTestUtils.setField(delivery, "push", push);

        delivery.on(new HrNotifier.Notice(101L, 3L, 10L, HrNotifier.Kind.HR_LEAVE_DECISION, "Leave approved", "ok", 77L));
        verify(inbox).createNotification(eq(101L), any(), any(), eq("Leave approved"), eq("ok"), eq("/hrm/leaves"),
                isNull(), eq(77L), any(), contains("HR_LEAVE_DECISION"), eq(3L));
        verify(push).send(eq(101L), eq("workforce"), eq("Leave approved"), eq("ok"), argThat(d -> "HR_LEAVE_DECISION".equals(d.get("type"))));
        verify(push).send(eq(101L), eq("field"), any(), any(), anyMap());

        delivery.on(new HrNotifier.Notice(102L, 3L, 10L, HrNotifier.Kind.HR_LEAVE_REQUEST, "Leave request", "x", 78L));
        verify(push).send(eq(102L), eq("workforce"), any(), any(), anyMap());
        verify(push, never()).send(eq(102L), eq("field"), any(), any(), anyMap());

        // A failing inbox write must not stop the push.
        doThrow(new RuntimeException("db down")).when(inbox).createNotification(eq(104L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        delivery.on(new HrNotifier.Notice(104L, 3L, 10L, HrNotifier.Kind.HR_PAYSLIP, "Payslip", "y", 1L));
        verify(push).send(eq(104L), eq("workforce"), any(), any(), anyMap());
    }

    @Test
    void everyKindHasAScreen() {
        for (HrNotifier.Kind k : HrNotifier.Kind.values()) {
            assertThat(HrNotifier.ROUTES.get(k)).as(k.name()).startsWith("/hrm");
            assertThat(HrNotifier.appsFor(k)).isNotEmpty();
        }
    }

    // ------------------------------------------------------------ leave

    private HrLeaveService leaveService(HrLeaveRequestRepository reqRepo, HrLeaveBalanceRepository balRepo, HrLeaveTypeRepository typeRepo) {
        HrLeaveService svc = new HrLeaveService(reqRepo, balRepo, typeRepo, employeeRepo);
        ReflectionTestUtils.setField(svc, "notifier", notifier);
        return svc;
    }

    private HrLeaveType casual(int levels) {
        return HrLeaveType.builder().id(5L).organization(org).leaveTypeName("Casual leave").defaultBalance(12)
                .isPaid(true).approvalLevels(levels).requiresHrApproval(false).allowNegativeBalance(false).build();
    }

    @Test
    @DisplayName("Applying for leave tells the reporting manager")
    void applyLeaveNotifiesManager() {
        HrLeaveRequestRepository reqRepo = mock(HrLeaveRequestRepository.class);
        HrLeaveBalanceRepository balRepo = mock(HrLeaveBalanceRepository.class);
        HrLeaveTypeRepository typeRepo = mock(HrLeaveTypeRepository.class);
        when(typeRepo.findById(5L)).thenReturn(Optional.of(casual(1)));
        when(balRepo.findByEmployeeIdAndLeaveTypeIdAndYear(eq(1L), eq(5L), anyInt())).thenReturn(Optional.of(
                HrLeaveBalance.builder().totalBalance(12.0).usedBalance(0.0).remainingBalance(12.0).build()));
        when(reqRepo.save(any())).thenAnswer(i -> { HrLeaveRequest r = i.getArgument(0); r.setId(900L); return r; });

        ApplyLeaveRequest req = new ApplyLeaveRequest();
        req.setLeaveTypeId(5L);
        req.setFromDate(LocalDate.now().plusDays(10));
        req.setToDate(LocalDate.now().plusDays(11));
        req.setTotalDays(2.0);
        leaveService(reqRepo, balRepo, typeRepo).applyLeave(staff, req);

        HrNotifier.Notice n = notices().get(0);
        assertThat(n.userId()).isEqualTo(102L);
        assertThat(n.kind()).isEqualTo(HrNotifier.Kind.HR_LEAVE_REQUEST);
        assertThat(n.title()).isEqualTo("Leave request from Ravi K");
        assertThat(n.body()).startsWith("Casual leave, ").contains("(2 days)");
        assertThat(n.referenceId()).isEqualTo(900L);
    }

    @Test
    @DisplayName("Level-1 approval asks HR for final approval; final approval and rejection tell the employee")
    void leaveDecisions() {
        HrLeaveRequestRepository reqRepo = mock(HrLeaveRequestRepository.class);
        HrLeaveBalanceRepository balRepo = mock(HrLeaveBalanceRepository.class);
        when(reqRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        HrLeaveRequest twoLevel = HrLeaveRequest.builder().id(901L).organizationId(10L).employee(staff).leaveType(casual(2))
                .fromDate(LocalDate.of(2026, 12, 28)).toDate(LocalDate.of(2026, 12, 28)).totalDays(1.0)
                .approvalStatus(LeaveApprovalStatus.PENDING).build();
        when(reqRepo.findByIdAndOrganizationId(901L, 10L)).thenReturn(Optional.of(twoLevel));
        HrLeaveService svc = leaveService(reqRepo, balRepo, mock(HrLeaveTypeRepository.class));

        svc.approveLeave(901L, 10L, 102L, new LeaveActionRequest());
        assertThat(notices()).singleElement().satisfies(n -> {
            assertThat(n.userId()).isEqualTo(103L);
            assertThat(n.title()).startsWith("Leave needs final approval");
        });

        when(balRepo.findByEmployeeAndTypeAndYearWithLock(anyLong(), anyLong(), anyInt())).thenReturn(Optional.empty());
        svc.approveLeave(901L, 10L, 103L, new LeaveActionRequest(), true);
        assertThat(notices()).last().satisfies(n -> {
            assertThat(n.userId()).isEqualTo(101L);
            assertThat(n.kind()).isEqualTo(HrNotifier.Kind.HR_LEAVE_DECISION);
            assertThat(n.title()).isEqualTo("Leave approved");
            assertThat(n.body()).contains("(1 day)");
        });

        HrLeaveRequest pending = HrLeaveRequest.builder().id(902L).organizationId(10L).employee(staff).leaveType(casual(1))
                .fromDate(LocalDate.of(2026, 12, 29)).toDate(LocalDate.of(2026, 12, 30)).totalDays(2.0)
                .approvalStatus(LeaveApprovalStatus.PENDING).build();
        when(reqRepo.findByIdAndOrganizationId(902L, 10L)).thenReturn(Optional.of(pending));
        LeaveActionRequest note = new LeaveActionRequest();
        note.setApproverRemarks("Year-end audit week");
        svc.rejectLeave(902L, 10L, 102L, note);
        assertThat(notices()).last().satisfies(n -> {
            assertThat(n.title()).isEqualTo("Leave not approved");
            assertThat(n.body()).endsWith("Note: Year-end audit week");
        });
    }

    // ------------------------------------------------------------ shifts and swaps

    @Test
    @DisplayName("Swap: colleague is asked, approvers are asked after they agree, both hear the decision")
    void swapFlow() {
        HrShiftSwapRepository swapRepo = mock(HrShiftSwapRepository.class);
        HrEmployeeShiftRepository shiftRepo = mock(HrEmployeeShiftRepository.class);
        HrEmployee colleague = employee(4L, 104L, "Asha");
        when(employeeRepo.findByIdAndOrganizationId(1L, 10L)).thenReturn(Optional.of(staff));
        when(employeeRepo.findByIdAndOrganizationId(4L, 10L)).thenReturn(Optional.of(colleague));
        LocalDate d1 = LocalDate.of(2026, 12, 26), d2 = LocalDate.of(2026, 12, 27);
        HrEmployeeShift s1 = HrEmployeeShift.builder().id(31L).employee(staff).shiftDate(d1).build();
        HrEmployeeShift s2 = HrEmployeeShift.builder().id(32L).employee(colleague).shiftDate(d2).build();
        when(shiftRepo.findByEmployeeIdAndShiftDate(1L, d1)).thenReturn(Optional.of(s1));
        when(shiftRepo.findByEmployeeIdAndShiftDate(4L, d2)).thenReturn(Optional.of(s2));
        when(swapRepo.save(any())).thenAnswer(i -> { HrShiftSwapRequest r = i.getArgument(0); if (r.getId() == null) r.setId(500L); return r; });
        HrShiftSwapService svc = new HrShiftSwapService(swapRepo, employeeRepo, shiftRepo);
        ReflectionTestUtils.setField(svc, "notifier", notifier);

        HrShiftSwapRequest swap = svc.requestSwap(10L, 1L, 4L, d1, d2, "Family function");
        assertThat(notices()).last().satisfies(n -> {
            assertThat(n.userId()).isEqualTo(104L);
            assertThat(n.kind()).isEqualTo(HrNotifier.Kind.HR_SWAP_REQUEST);
        });

        swap.setStatus("PENDING_COLLEAGUE");
        when(swapRepo.findById(500L)).thenReturn(Optional.of(swap));
        svc.colleagueRespond(10L, 500L, 4L, true, null);
        assertThat(notices()).last().satisfies(n -> {
            assertThat(n.userId()).isEqualTo(102L);
            assertThat(n.kind()).isEqualTo(HrNotifier.Kind.HR_SWAP_APPROVAL);
        });

        svc.managerRespond(10L, 500L, true, 102L, null);
        List<HrNotifier.Notice> all = notices();
        assertThat(all.subList(all.size() - 2, all.size())).extracting(HrNotifier.Notice::userId).containsExactly(101L, 104L);
        assertThat(all.get(all.size() - 1).title()).isEqualTo("Shift swap approved");
    }

    // ------------------------------------------------------------ payslips

    @Test
    @DisplayName("Publishing payslips tells each employee their net pay")
    void payslipPublished() {
        HrPayrollRunRepository runRepo = mock(HrPayrollRunRepository.class);
        HrPayslipRepository slipRepo = mock(HrPayslipRepository.class);
        HrPayrollRun run = HrPayrollRun.builder().id(55L).organizationId(10L).payrollMonth(12).payrollYear(2026).status("APPROVED").build();
        when(runRepo.findById(55L)).thenReturn(Optional.of(run));
        when(slipRepo.findByPayrollRunId(55L)).thenReturn(List.of(
                HrPayslip.builder().id(1L).employee(staff).payrollRun(run).netSalary(new BigDecimal("123456.40")).build(),
                HrPayslip.builder().id(2L).employee(manager).payrollRun(run).netSalary(new BigDecimal("50000")).build()));
        HrPayrollService payroll = new HrPayrollService(runRepo, slipRepo, mock(HrSalaryStructureRepository.class),
                mock(HrSalaryComponentRepository.class), employeeRepo, mock(HrAttendanceRepository.class));
        ReflectionTestUtils.setField(payroll, "notifier", notifier);

        payroll.publishPayslips(10L, 55L);
        assertThat(notices()).hasSize(2);
        assertThat(notices().get(0).title()).isEqualTo("Payslip for December 2026");
        assertThat(notices().get(0).body()).contains("Net pay ₹1,23,456");
    }

    // ------------------------------------------------------------ reminders

    private final HrEmployeeShiftRepository shiftRepo = mock(HrEmployeeShiftRepository.class);
    private final HrAttendanceRepository attRepo = mock(HrAttendanceRepository.class);
    private final HrLeaveRequestRepository leaveRepo = mock(HrLeaveRequestRepository.class);
    private final HrEmployeeDocumentRepository docRepo = mock(HrEmployeeDocumentRepository.class);

    private HrReminderScheduler scheduler(LocalDateTime now) {
        Clock clock = Clock.fixed(now.atZone(ZoneId.of("Asia/Kolkata")).toInstant(), ZoneId.of("Asia/Kolkata"));
        return new HrReminderScheduler(shiftRepo, attRepo, leaveRepo, docRepo, notifier, clock);
    }

    private HrEmployeeShift morningShift(long id, HrEmployee e, LocalDate date) {
        HrShift shift = HrShift.builder().id(7L).organization(org).shiftName("Morning shift")
                .startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(17, 0)).gracePeriodMinutes(10).build();
        return HrEmployeeShift.builder().id(id).organizationId(10L).employee(e).shift(shift).shiftDate(date).build();
    }

    @Test
    @DisplayName("Missed check-in is due 15 minutes after start + grace, and only while the shift runs")
    void overdueWindow() {
        LocalDate d = LocalDate.of(2026, 12, 23);
        HrEmployeeShift s = morningShift(1L, staff, d);
        assertThat(HrReminderScheduler.isOverdue(s, d.atTime(9, 24))).isFalse();
        assertThat(HrReminderScheduler.isOverdue(s, d.atTime(9, 25))).isTrue();
        assertThat(HrReminderScheduler.isOverdue(s, d.atTime(17, 0))).isFalse();
        HrEmployeeShift night = morningShift(2L, staff, d);
        night.getShift().setStartTime(LocalTime.of(22, 0));
        night.getShift().setEndTime(LocalTime.of(6, 0));
        assertThat(HrReminderScheduler.isOverdue(night, d.atTime(23, 0))).as("overnight shift").isTrue();
    }

    @Test
    @DisplayName("Missed check-in: reminded once; not when checked in, on leave, or losing the claim")
    void missedCheckIns() {
        LocalDate d = LocalDate.of(2026, 12, 23);
        HrEmployee checkedIn = employee(5L, 105L, "Kiran");
        HrEmployee onLeave = employee(6L, 106L, "Lata");
        HrEmployee other = employee(8L, 108L, "Om");
        when(shiftRepo.findByShiftDateAndMissedCheckInAlertedAtIsNull(d)).thenReturn(List.of(
                morningShift(1L, staff, d), morningShift(2L, checkedIn, d), morningShift(3L, onLeave, d), morningShift(4L, other, d)));
        when(attRepo.findByEmployeeIdAndAttendanceDate(5L, d)).thenReturn(Optional.of(
                HrAttendance.builder().firstCheckIn(LocalTime.of(9, 2)).attendanceStatus(AttendanceStatus.PRESENT).build()));
        when(leaveRepo.findByEmployeeIdAndOrganizationIdAndApprovalStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual(
                eq(6L), eq(10L), eq(LeaveApprovalStatus.APPROVED), eq(d), eq(d))).thenReturn(List.of(new HrLeaveRequest()));
        when(shiftRepo.claimMissedCheckInAlert(eq(1L), any())).thenReturn(1);
        when(shiftRepo.claimMissedCheckInAlert(eq(4L), any())).thenReturn(0); // another server sent it

        int sent = scheduler(d.atTime(9, 40)).sendMissedCheckInReminders();
        assertThat(sent).isEqualTo(1);
        assertThat(notices()).singleElement().satisfies(n -> {
            assertThat(n.userId()).isEqualTo(101L);
            assertThat(n.kind()).isEqualTo(HrNotifier.Kind.HR_MISSED_CHECK_IN);
            assertThat(n.body()).contains("Morning shift on 23 Dec, 09:00–17:00");
        });
        verify(shiftRepo, never()).claimMissedCheckInAlert(eq(2L), any());
        verify(shiftRepo, never()).claimMissedCheckInAlert(eq(3L), any());
    }

    @Test
    void expiryStages() {
        LocalDate t = LocalDate.of(2026, 12, 23);
        assertThat(HrReminderScheduler.stageDue(t.plusDays(31), t)).isZero();
        assertThat(HrReminderScheduler.stageDue(t.plusDays(30), t)).isEqualTo(1);
        assertThat(HrReminderScheduler.stageDue(t.plusDays(7), t)).isEqualTo(2);
        assertThat(HrReminderScheduler.stageDue(t, t)).isEqualTo(2);
        assertThat(HrReminderScheduler.stageDue(t.minusDays(1), t)).isEqualTo(3);
    }

    @Test
    @DisplayName("Expiring document: employee and HR are told once per stage")
    void documentExpiry() {
        LocalDate t = LocalDate.of(2026, 12, 23);
        HrEmployeeDocument soon = HrEmployeeDocument.builder().id(61L).organizationId(10L).employee(staff)
                .documentName("Police verification").expiryDate(t.plusDays(5)).expiryReminderStage(1).build();
        HrEmployeeDocument alreadyTold = HrEmployeeDocument.builder().id(62L).organizationId(10L).employee(staff)
                .documentName("Driving licence").expiryDate(t.plusDays(20)).expiryReminderStage(1).build();
        when(docRepo.findByExpiryDateBetweenAndExpiryReminderStageLessThan(t.minusDays(7), t.plusDays(30), 3))
                .thenReturn(List.of(soon, alreadyTold));
        when(docRepo.claimExpiryReminder(61L, 2)).thenReturn(1);

        int sent = scheduler(t.atTime(9, 0)).sendDocumentExpiryReminders();
        assertThat(sent).isEqualTo(1);
        List<HrNotifier.Notice> n = notices();
        assertThat(n).extracting(HrNotifier.Notice::userId).containsExactly(101L, 103L);
        assertThat(n.get(0).body()).isEqualTo("Your Police verification expires on 28 Dec. Please share a renewed copy with HR.");
        assertThat(n.get(1).kind()).isEqualTo(HrNotifier.Kind.HR_DOCUMENT_EXPIRY_REVIEW);
        verify(docRepo, never()).claimExpiryReminder(eq(62L), anyInt());
    }

    @Test
    void indianRupeeFormatting() {
        assertThat(HrNotices.rupees(new BigDecimal("123456.4"))).isEqualTo("₹1,23,456");
        assertThat(HrNotices.rupees(null)).isEqualTo("₹0");
        assertThat(HrNotices.indianGrouping(999)).isEqualTo("999");
        assertThat(HrNotices.indianGrouping(1000)).isEqualTo("1,000");
        assertThat(HrNotices.indianGrouping(100000)).isEqualTo("1,00,000");
        assertThat(HrNotices.indianGrouping(12345678)).isEqualTo("1,23,45,678");
        assertThat(HrNotices.indianGrouping(-50000)).isEqualTo("-50,000");
    }
}
