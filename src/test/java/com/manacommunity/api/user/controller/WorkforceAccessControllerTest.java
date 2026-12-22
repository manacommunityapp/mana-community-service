package com.manacommunity.api.user.controller;

import com.manacommunity.api.fresh.vendor.dto.VendorStaffDto;
import com.manacommunity.api.fresh.vendor.model.VendorStaffRole;
import com.manacommunity.api.fresh.vendor.service.FreshVendorStaffService;
import com.manacommunity.api.health.entity.HealthDoctor;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import com.manacommunity.api.mobility.repository.MobilityDriverRepository;
import com.manacommunity.api.user.dto.WorkforceAccessDto;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkforceAccessControllerTest {

    @Mock private FreshVendorStaffService vendorStaffService;
    @Mock private MobilityDriverRepository mobilityDriverRepository;
    @Mock private HomeServiceWorkerRepository homeServiceWorkerRepository;
    @Mock private HealthDoctorRepository healthDoctorRepository;
    @Mock private HrEmployeeRepository hrEmployeeRepository;
    @Mock private HrEmployeeRoleRepository hrEmployeeRoleRepository;
    @InjectMocks private WorkforceAccessController controller;

    @Test
    void derivesCapabilitiesFromLinkedWorkforceAndClinicalRecords() {
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getId()).thenReturn(77L);

        VendorStaffDto packer = VendorStaffDto.builder()
                .id(1L).vendorId(19L).userId(77L).vendorRole(VendorStaffRole.PACKING_STAFF).isActive(true)
                .build();
        VendorStaffDto delivery = VendorStaffDto.builder()
                .id(2L).vendorId(21L).userId(77L).vendorRole(VendorStaffRole.DELIVERY_STAFF).isActive(true)
                .build();

        when(vendorStaffService.getMyMemberships(77L)).thenReturn(List.of(packer, delivery));
        when(mobilityDriverRepository.existsByUserId(77L)).thenReturn(true);
        when(homeServiceWorkerRepository.existsByUserIdAndActiveTrue("77")).thenReturn(true);
        when(healthDoctorRepository.findByAppUserId(77L)).thenReturn(Optional.of(new HealthDoctor()));

        WorkforceAccessDto dto = controller.getMyAccess(principal).getBody();
        assertThat(dto).isNotNull();
        assertThat(dto.isHasDriverProfile()).isTrue();
        assertThat(dto.isHasTechnicianProfile()).isTrue();
        assertThat(dto.isHasDoctorProfile()).isTrue();
        assertThat(dto.getFreshVendorMemberships()).hasSize(2);
        assertThat(dto.getDerivedCapabilities()).containsExactlyInAnyOrder(
                "FIELD_DRIVER", "FIELD_TECHNICIAN", "HEALTH_DOCTOR",
                "PACKING_STAFF", "DELIVERY_STAFF", "FIELD_DELIVERY"
        );
        assertThat(dto.getDerivedCapabilities()).doesNotContain("PARTNER_FINANCE");
    }

    @Test
    void grantsPartnerFinanceCapabilityOnlyToFinancialStaffRoles() {
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getId()).thenReturn(88L);

        VendorStaffDto accountant = VendorStaffDto.builder()
                .id(3L).vendorId(19L).userId(88L).vendorRole(VendorStaffRole.VENDOR_ACCOUNTANT).isActive(true)
                .build();
        when(vendorStaffService.getMyMemberships(88L)).thenReturn(List.of(accountant));
        when(mobilityDriverRepository.existsByUserId(88L)).thenReturn(false);
        when(homeServiceWorkerRepository.existsByUserIdAndActiveTrue("88")).thenReturn(false);
        when(healthDoctorRepository.findByAppUserId(88L)).thenReturn(Optional.empty());

        WorkforceAccessDto dto = controller.getMyAccess(principal).getBody();
        assertThat(dto).isNotNull();
        assertThat(dto.getDerivedCapabilities()).contains("VENDOR_ACCOUNTANT", "PARTNER_FINANCE");
    }

    private UserPrincipal noOtherRecords(long userId) {
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getId()).thenReturn(userId);
        when(vendorStaffService.getMyMemberships(userId)).thenReturn(List.of());
        when(mobilityDriverRepository.existsByUserId(userId)).thenReturn(false);
        when(homeServiceWorkerRepository.existsByUserIdAndActiveTrue(String.valueOf(userId))).thenReturn(false);
        when(healthDoctorRepository.findByAppUserId(userId)).thenReturn(Optional.empty());
        return principal;
    }

    private static HrEmployee employee(long id, EmploymentStatus status) {
        HrEmployee employee = new HrEmployee();
        employee.setId(id);
        employee.setEmploymentStatus(status);
        return employee;
    }

    private static HrEmployeeRole role(HrmRole hrmRole) {
        HrEmployeeRole role = new HrEmployeeRole();
        role.setRole(hrmRole);
        return role;
    }

    @Test
    void reportsHrEmployeeAndTheHrRolesTheyHold() {
        UserPrincipal principal = noOtherRecords(90L);
        when(hrEmployeeRepository.findByManaUserId(90L)).thenReturn(List.of(
                employee(501L, EmploymentStatus.ACTIVE), employee(502L, EmploymentStatus.RESIGNED)));
        when(hrEmployeeRoleRepository.findByEmployeeIdInAndIsActiveTrue(List.of(501L)))
                .thenReturn(List.of(role(HrmRole.MANAGER), role(HrmRole.HR_ADMIN), role(HrmRole.EMPLOYEE)));

        WorkforceAccessDto dto = controller.getMyAccess(principal).getBody();
        assertThat(dto).isNotNull();
        assertThat(dto.getDerivedCapabilities())
                .containsExactlyInAnyOrder("HR_EMPLOYEE", "HR_LINE_MANAGER", "HR_ADMIN");
    }

    @Test
    void formerEmployeesGetNoHrCapability() {
        UserPrincipal principal = noOtherRecords(91L);
        when(hrEmployeeRepository.findByManaUserId(91L)).thenReturn(List.of(
                employee(601L, EmploymentStatus.TERMINATED), employee(602L, EmploymentStatus.SUSPENDED)));

        WorkforceAccessDto dto = controller.getMyAccess(principal).getBody();
        assertThat(dto).isNotNull();
        assertThat(dto.getDerivedCapabilities()).isEmpty();
        verifyNoInteractions(hrEmployeeRoleRepository);
    }
}
