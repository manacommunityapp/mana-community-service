package com.manacommunity.api.user.controller;

import com.manacommunity.api.fresh.vendor.dto.VendorStaffDto;
import com.manacommunity.api.fresh.vendor.model.VendorStaffRole;
import com.manacommunity.api.fresh.vendor.service.FreshVendorStaffService;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.mobility.repository.MobilityDriverRepository;
import com.manacommunity.api.user.dto.WorkforceAccessDto;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Resolves the signed-in caller's operational workforce and clinical capabilities
 * across linked domain tables (drivers, technicians, Fresh vendor staff, and doctors)
 * without mutating core resident role assignments.
 */
@RestController
@RequestMapping("/api/v1/workforce/access")
@RequiredArgsConstructor
public class WorkforceAccessController {

    private final FreshVendorStaffService vendorStaffService;
    private final MobilityDriverRepository mobilityDriverRepository;
    private final HomeServiceWorkerRepository homeServiceWorkerRepository;
    private final HealthDoctorRepository healthDoctorRepository;

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<WorkforceAccessDto> getMyAccess(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            return ResponseEntity.ok(WorkforceAccessDto.builder()
                    .freshVendorMemberships(List.of())
                    .derivedCapabilities(List.of())
                    .build());
        }
        Long userId = principal.getId();
        List<VendorStaffDto> memberships = vendorStaffService.getMyMemberships(userId);
        boolean hasDriver = mobilityDriverRepository.existsByUserId(userId);
        boolean hasTechnician = homeServiceWorkerRepository.existsByUserIdAndActiveTrue(String.valueOf(userId));
        boolean hasDoctor = healthDoctorRepository.findByAppUserId(userId).isPresent();

        Set<String> caps = new LinkedHashSet<>();
        if (hasDriver) caps.add("FIELD_DRIVER");
        if (hasTechnician) caps.add("FIELD_TECHNICIAN");
        if (hasDoctor) caps.add("HEALTH_DOCTOR");

        for (VendorStaffDto m : memberships) {
            VendorStaffRole staffRole = m.getVendorRole();
            if (staffRole == null) continue;
            caps.add(staffRole.name());
            if (staffRole == VendorStaffRole.DELIVERY_STAFF
                    || staffRole == VendorStaffRole.VENDOR_OWNER
                    || staffRole == VendorStaffRole.VENDOR_MANAGER) {
                caps.add("FIELD_DELIVERY");
            }
            if (staffRole == VendorStaffRole.VENDOR_OWNER
                    || staffRole == VendorStaffRole.VENDOR_MANAGER
                    || staffRole == VendorStaffRole.VENDOR_ACCOUNTANT) {
                caps.add("PARTNER_FINANCE");
            }
        }

        return ResponseEntity.ok(WorkforceAccessDto.builder()
                .userId(userId)
                .hasDriverProfile(hasDriver)
                .hasTechnicianProfile(hasTechnician)
                .hasDoctorProfile(hasDoctor)
                .freshVendorMemberships(memberships)
                .derivedCapabilities(List.copyOf(caps))
                .build());
    }
}
