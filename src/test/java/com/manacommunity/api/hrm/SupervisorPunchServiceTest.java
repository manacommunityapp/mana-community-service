package com.manacommunity.api.hrm;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.hrm.dto.CheckInRequest;
import com.manacommunity.api.hrm.entity.HrAttendance;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrAttendanceRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import com.manacommunity.api.hrm.service.HrAttendanceService;
import com.manacommunity.api.hrm.service.SupervisorPunchService;
import com.manacommunity.api.hrm.service.SupervisorPunchService.Direction;
import com.manacommunity.api.hrm.service.SupervisorPunchService.PunchRequest;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SupervisorPunchServiceTest {

    private final HrEmployeeRepository employees = mock(HrEmployeeRepository.class);
    private final HrEmployeeRoleRepository roles = mock(HrEmployeeRoleRepository.class);
    private final HrAttendanceRepository attendance = mock(HrAttendanceRepository.class);
    private final HrAttendanceService attendanceService = mock(HrAttendanceService.class);
    private final ExpoPushService push = mock(ExpoPushService.class);
    private final SupervisorPunchService service = new SupervisorPunchService(employees, roles, attendance, attendanceService);

    private final HrOrganization org = HrOrganization.builder().id(5L).communityId(7L).build();
    private HrEmployee supervisor;
    private HrEmployee ravi;
    private HrEmployee meena;
    private HrEmployee other;
    private AppUser user;

    private HrEmployee employee(long id, String first, Long manager) {
        return HrEmployee.builder().id(id).organization(org).firstName(first).lastName("K").employeeCode("E" + id)
                .manaUserId(100 + id).reportingManagerId(manager).employmentStatus(EmploymentStatus.ACTIVE).build();
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "push", push);
        supervisor = employee(1L, "Sunita", null);
        ravi = employee(2L, "Ravi", 1L);
        meena = employee(3L, "Meena", 1L);
        other = employee(4L, "Arun", 9L);
        user = new AppUser();
        user.setId(101L);
        user.setFullName("Sunita K");
        when(employees.findByOrganizationIdAndManaUserId(5L, 101L)).thenReturn(Optional.of(supervisor));
        when(employees.findDirectReports(1L)).thenReturn(List.of(ravi, meena));
        when(employees.findByOrganizationIdAndEmploymentStatusIn(eq(5L), any())).thenReturn(List.of(supervisor, ravi, meena, other));
        when(attendance.findByEmployeeIdAndAttendanceDate(anyLong(), any())).thenReturn(Optional.empty());
    }

    private void role(HrmRole role) {
        when(roles.findByOrganizationIdAndEmployeeIdAndIsActiveTrue(5L, 1L)).thenReturn(role == null ? List.of()
                : List.of(HrEmployeeRole.builder().organizationId(5L).role(role).isActive(true).build()));
    }

    private PunchRequest in(Long... ids) {
        return new PunchRequest(List.of(ids), Direction.IN, 17.44, 78.38, "PHONE-1");
    }

    @Test
    void aManagerSeesOnlyTheirDirectReportsWithTodaysStatus() {
        role(HrmRole.MANAGER);
        when(attendance.findByEmployeeIdAndAttendanceDate(2L, LocalDate.now()))
                .thenReturn(Optional.of(HrAttendance.builder().firstCheckIn(LocalTime.of(9, 5)).build()));

        var team = service.team(user, 5L);

        assertThat(team).extracting(SupervisorPunchService.TeamMember::name).containsExactly("Meena K", "Ravi K");
        assertThat(team).filteredOn(m -> m.employeeId() == 2L).singleElement()
                .satisfies(m -> assertThat(m.status()).isEqualTo("IN"));
    }

    @Test
    void hrSeesTheWholeOrganisationButNotThemselves() {
        role(HrmRole.HR_MANAGER);
        assertThat(service.team(user, 5L)).extracting(SupervisorPunchService.TeamMember::employeeId)
                .containsExactlyInAnyOrder(2L, 3L, 4L);
    }

    @Test
    void anOrdinaryEmployeeCannotPunchForOthers() {
        role(HrmRole.EMPLOYEE);
        assertThatThrownBy(() -> service.punch(user, 5L, in(2L))).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(attendanceService);
    }

    @Test
    void aSupervisorWhoHasLeftIsRefused() {
        role(HrmRole.HR_ADMIN);
        supervisor.setEmploymentStatus(EmploymentStatus.RESIGNED);
        assertThatThrownBy(() -> service.team(user, 5L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.punch(user, 5L, in(2L))).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(attendanceService);
    }

    @Test
    void someoneOutsideTheOrganisationIsRefused() {
        when(employees.findByOrganizationIdAndManaUserId(5L, 101L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.team(user, 5L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void eachPunchIsRecordedAsTheSupervisorsAndTheWorkerIsTold() {
        role(HrmRole.MANAGER);
        var results = service.punch(user, 5L, in(2L, 3L, 2L));

        assertThat(results).hasSize(2).allMatch(SupervisorPunchService.PunchResult::ok);
        ArgumentCaptor<CheckInRequest> req = ArgumentCaptor.forClass(CheckInRequest.class);
        verify(attendanceService).checkInFor(eq(5L), eq(2L), req.capture(), eq(101L));
        assertThat(req.getValue().getSource()).isEqualTo("SUPERVISOR");
        assertThat(req.getValue().getLatitude()).isEqualTo(17.44);
        verify(attendanceService).checkInFor(eq(5L), eq(3L), any(), eq(101L));
        verify(push).sendToUser(eq(102L), anyString(), contains("Sunita K checked you in"), anyMap(), anyString());
    }

    @Test
    void aWorkerOutsideTheTeamIsSkippedAndOneFailureDoesNotStopTheRest() {
        role(HrmRole.MANAGER);
        when(attendanceService.checkInFor(eq(5L), eq(2L), any(), anyLong()))
                .thenThrow(new IllegalStateException("Already checked in today"));

        var results = service.punch(user, 5L, in(2L, 4L, 3L));

        assertThat(results).extracting(SupervisorPunchService.PunchResult::ok).containsExactly(false, false, true);
        assertThat(results.get(0).message()).isEqualTo("Already checked in today");
        assertThat(results.get(1).message()).isEqualTo("Not in your team.");
        verify(attendanceService, never()).checkInFor(eq(5L), eq(4L), any(), anyLong());
    }

    @Test
    void aPunchNeedsTheSupervisorsLocation() {
        role(HrmRole.MANAGER);
        assertThatThrownBy(() -> service.punch(user, 5L, new PunchRequest(List.of(2L), Direction.IN, null, null, null)))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("location");
    }

    @Test
    void checkOutGoesThroughTheNormalCheckOut() {
        role(HrmRole.MANAGER);
        service.punch(user, 5L, new PunchRequest(List.of(3L), Direction.OUT, 17.44, 78.38, null));
        verify(attendanceService).checkOutFor(eq(5L), eq(3L), any(), eq(101L));
    }
}
