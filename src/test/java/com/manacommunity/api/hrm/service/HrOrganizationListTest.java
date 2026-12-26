package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.dto.OrganizationResponse;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The list tells the caller which organisations they run, work for, or neither. */
class HrOrganizationListTest {

    private static final long SOCIETY = 5L;
    private static final long PERSON = 101L;

    private final HrOrganizationRepository organizations = mock(HrOrganizationRepository.class);
    private final HrEmployeeRepository employees = mock(HrEmployeeRepository.class);
    private final HrEmployeeRoleRepository roles = mock(HrEmployeeRoleRepository.class);
    private final HrOrganizationService service = new HrOrganizationService(organizations, mock(HrBranchRepository.class),
            mock(HrDepartmentRepository.class), mock(HrDesignationRepository.class), mock(HrHolidayRepository.class),
            mock(HrRbacService.class), employees, roles);

    private static HrOrganization organization(long id) {
        return HrOrganization.builder().id(id).communityId(SOCIETY).organizationName("Org " + id).build();
    }

    private static HrEmployeeRole held(long organization, HrmRole role) {
        return HrEmployeeRole.builder().organizationId(organization).role(role).isActive(true).build();
    }

    @Test
    void givesTheHighestRoleInEachOrganisation() {
        when(organizations.findByCommunityId(SOCIETY)).thenReturn(List.of(organization(1), organization(2), organization(3)));
        when(employees.findByManaUserId(PERSON)).thenReturn(List.of(
                HrEmployee.builder().id(11L).organization(organization(1)).build(),
                HrEmployee.builder().id(12L).organization(organization(2)).build()));
        when(roles.findByEmployeeIdInAndIsActiveTrue(List.of(11L, 12L))).thenReturn(List.of(
                held(1, HrmRole.MANAGER), held(1, HrmRole.HR_ADMIN), held(1, HrmRole.EMPLOYEE)));

        assertThat(service.listOrganizations(SOCIETY, PERSON))
                .extracting(OrganizationResponse::getId, OrganizationResponse::getMyRole)
                .containsExactly(tuple(1L, HrmRole.HR_ADMIN), tuple(2L, HrmRole.EMPLOYEE), tuple(3L, null));
    }

    @Test
    void givesNoRoleWhereThePersonHasLeft() {
        when(organizations.findByCommunityId(SOCIETY)).thenReturn(List.of(organization(1), organization(2)));
        when(employees.findByManaUserId(PERSON)).thenReturn(List.of(
                HrEmployee.builder().id(11L).organization(organization(1)).employmentStatus(EmploymentStatus.RESIGNED).build(),
                HrEmployee.builder().id(12L).organization(organization(2)).employmentStatus(EmploymentStatus.ON_NOTICE).build()));
        when(roles.findByEmployeeIdInAndIsActiveTrue(List.of(12L))).thenReturn(List.of(held(2, HrmRole.MANAGER)));
        when(roles.findByEmployeeIdInAndIsActiveTrue(List.of(11L, 12L))).thenReturn(List.of(
                held(1, HrmRole.HR_ADMIN), held(2, HrmRole.MANAGER)));

        assertThat(service.listOrganizations(SOCIETY, PERSON))
                .extracting(OrganizationResponse::getId, OrganizationResponse::getMyRole)
                .containsExactly(tuple(1L, null), tuple(2L, HrmRole.MANAGER));
    }
}
