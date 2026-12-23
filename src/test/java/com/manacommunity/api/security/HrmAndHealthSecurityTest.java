package com.manacommunity.api.security;

import com.manacommunity.api.health.controller.HealthDirectoryApiController;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.hrm.controller.HrAttendanceController;
import com.manacommunity.api.hrm.controller.HrPayrollController;
import com.manacommunity.api.hrm.dto.AttendanceCorrectionRequest;
import com.manacommunity.api.hrm.service.HrAttendanceService;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrPayrollService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HrmAndHealthSecurityTest {

    @Mock private HrAttendanceService attendanceService;
    @Mock private HrPayrollService payrollService;
    @Mock private HrEmployeeService employeeService;
    @Mock private LoggedInUserService loggedInUserService;
    @Mock private HealthDomainService healthDomainService;

    private HrAttendanceController attendanceController;
    private HrPayrollController payrollController;
    private HealthDirectoryApiController healthController;

    private UserPrincipal regularEmployee;
    private AppUser callerUser;

    @BeforeEach
    void setUp() {
        attendanceController = new HrAttendanceController(attendanceService, employeeService, loggedInUserService);
        payrollController = new HrPayrollController(payrollService, employeeService, loggedInUserService,
                mock(com.manacommunity.api.hrm.service.HrPayrollDocumentService.class),
                mock(com.manacommunity.api.hrm.service.HrStatutoryProfileService.class));
        healthController = new HealthDirectoryApiController(healthDomainService);

        regularEmployee = new UserPrincipal(
                301L, "staff@mana.local", "",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 10L);
        Community c10 = Community.builder().id(10L).name("Comm 10").build();
        callerUser = AppUser.builder().id(301L).community(c10).fullName("Staff Member").build();
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("HrAttendanceController enforces manager access; HrPayrollController enforces HR access")
    void hrmControllersBlockNonManagersAcrossAttendanceAndPayroll() {
        when(loggedInUserService.resolve(regularEmployee)).thenReturn(callerUser);
        doThrow(new AccessDeniedException("Insufficient role: HR_ADMIN, HR_MANAGER or MANAGER required"))
                .when(employeeService).verifyManagerAccess(5L, 301L);
        doThrow(new AccessDeniedException("Insufficient role: HR_ADMIN or HR_MANAGER required"))
                .when(employeeService).verifyHrAccess(5L, 301L);

        assertThatThrownBy(() -> attendanceController.getAttendanceReport(5L, LocalDate.now(), 0, 20, regularEmployee))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> attendanceController.correctAttendance(
                99L, 5L, new AttendanceCorrectionRequest(), regularEmployee))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> attendanceController.approveOvertime(99L, 5L, regularEmployee))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> attendanceController.getDailySummary(5L, LocalDate.now(), regularEmployee))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> attendanceController.getEmployeeAttendanceRecords(5L, 88L, "2026-12", regularEmployee))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> payrollController.createRun(5L, Map.of("month", 12, "year", 2026), regularEmployee))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> payrollController.approveRun(5L, 12L, regularEmployee))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> payrollController.publishPayslips(5L, 12L, regularEmployee))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(attendanceService);
        verifyNoInteractions(payrollService);
    }

    @Test
    @DisplayName("HealthDirectoryApiController rejects unauthenticated private calls and cross-tenant spoofing")
    void healthControllerEnforcesAuthAndTenantIsolation() {
        assertThatThrownBy(() -> healthController.getMyAppointments(null, null))
                .isInstanceOf(ResponseStatusException.class);

        assertThatThrownBy(() -> healthController.getMyAppointments(regularEmployee, 99L))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Cross-tenant");

        healthController.getMyAppointments(regularEmployee, 10L);
        verify(healthDomainService).getMyAppointments(10L, 301L);
    }
}
