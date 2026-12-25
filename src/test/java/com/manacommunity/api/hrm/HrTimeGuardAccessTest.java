package com.manacommunity.api.hrm;

import com.manacommunity.api.hrm.controller.HrTimeGuardController;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.entity.HrTimeGuardAnomaly;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.hrm.repository.HrTimeGuardAnomalyRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** HR staff of the organisation can see and decide attendance alerts from the Workforce app. */
class HrTimeGuardAccessTest {

    private final HrTimeGuardAnomalyRepository anomalies = mock(HrTimeGuardAnomalyRepository.class);
    private final HrOrganizationRepository orgs = mock(HrOrganizationRepository.class);
    private final LoggedInUserService users = mock(LoggedInUserService.class);
    private final HrEmployeeRepository employees = mock(HrEmployeeRepository.class);
    private final HrEmployeeRoleRepository roles = mock(HrEmployeeRoleRepository.class);
    private final HrTimeGuardController controller = new HrTimeGuardController(anomalies, orgs, users, employees, roles);
    private final UserPrincipal principal = mock(UserPrincipal.class);
    private AppUser user;

    @BeforeEach
    void setUp() {
        Community c = new Community();
        c.setId(7L);
        user = new AppUser();
        user.setId(101L);
        user.setRole("STAFF");
        user.setCommunity(c);
        when(users.resolve(principal)).thenReturn(user);
        when(orgs.findById(5L)).thenReturn(Optional.of(HrOrganization.builder().id(5L).communityId(7L).build()));
        when(employees.findByOrganizationIdAndManaUserId(5L, 101L)).thenReturn(Optional.of(
                HrEmployee.builder().id(70L).employmentStatus(EmploymentStatus.ACTIVE).build()));
        when(anomalies.findByOrganizationIdOrderByEventTimestampDesc(5L)).thenReturn(List.of());
    }

    @Test
    void anHrManagerOfTheOrganisationSeesAlerts() {
        when(roles.existsByOrganizationIdAndEmployeeIdAndRoleAndIsActiveTrue(5L, 70L, HrmRole.HR_MANAGER)).thenReturn(true);
        assertThat(controller.getAnomalies(5L, principal)).isEmpty();
        assertThat(controller.getStats(5L, principal).totalAnomalies()).isZero();
    }

    @Test
    void anOrdinaryEmployeeDoesNot() {
        assertThatThrownBy(() -> controller.getAnomalies(5L, principal)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void theSocietyOfficeStillDoes() {
        user.setRole("COMMUNITY_ADMIN");
        assertThat(controller.getAnomalies(5L, principal)).isEmpty();
        verifyNoInteractions(roles);
    }

    @Test
    void onlyKnownDecisionsAreAccepted() {
        user.setRole("HR_ADMIN");
        HrTimeGuardAnomaly a = HrTimeGuardAnomaly.builder().id("A1").organizationId(5L).status("FLAGGED").build();
        when(anomalies.findById("A1")).thenReturn(Optional.of(a));
        when(anomalies.save(any())).thenAnswer(inv -> inv.getArgument(0));

        HrTimeGuardController.ResolveAnomalyRequest bad = new HrTimeGuardController.ResolveAnomalyRequest();
        bad.setStatus("WHATEVER");
        assertThatThrownBy(() -> controller.resolveAnomaly(5L, "A1", bad, principal)).isInstanceOf(IllegalArgumentException.class);

        HrTimeGuardController.ResolveAnomalyRequest ok = new HrTimeGuardController.ResolveAnomalyRequest();
        ok.setStatus("dismissed");
        ok.setActionTaken("False alarm: phone GPS drifted");
        assertThat(controller.resolveAnomaly(5L, "A1", ok, principal).getStatus()).isEqualTo("DISMISSED");
    }
}
