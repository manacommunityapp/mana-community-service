package com.manacommunity.api.user.controller;

import com.manacommunity.api.fresh.vendor.dto.VendorStaffDto;
import com.manacommunity.api.fresh.vendor.model.VendorStaffRole;
import com.manacommunity.api.fresh.vendor.service.FreshVendorStaffService;
import com.manacommunity.api.health.entity.HealthDoctor;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkforceAccessControllerTest {

    @Mock private FreshVendorStaffService vendorStaffService;
    @Mock private MobilityDriverRepository mobilityDriverRepository;
    @Mock private HomeServiceWorkerRepository homeServiceWorkerRepository;
    @Mock private HealthDoctorRepository healthDoctorRepository;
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
}
