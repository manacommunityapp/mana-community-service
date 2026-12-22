package com.manacommunity.api.user.controller;

import com.manacommunity.api.fresh.vendor.dto.VendorStaffDto;
import com.manacommunity.api.fresh.vendor.model.VendorStaffRole;
import com.manacommunity.api.fresh.vendor.service.FreshVendorStaffService;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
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
 * across linked domain tables (drivers, technicians, Fresh vendor staff, doctors and
 * HRM employees) without mutating core resident role assignments.
 *
 * <p>HRM capabilities: {@code HR_EMPLOYEE} for an active or on-notice employee record,
 * and {@code HR_ADMIN}, {@code HR_MANAGER} or {@code HR_LINE_MANAGER} (HRM's MANAGER) for
 * the HR roles those records hold. The HRM endpoints still check the organisation's roles.
 */
@RestController
@RequestMapping("/api/v1/workforce/access")
@RequiredArgsConstructor
public class WorkforceAccessController {

    private final FreshVendorStaffService vendorStaffService;
    private final MobilityDriverRepository mobilityDriverRepository;
    private final HomeServiceWorkerRepository homeServiceWorkerRepository;
    private final HealthDoctorRepository healthDoctorRepository;
    private final HrEmployeeRepository hrEmployeeRepository;
    private final HrEmployeeRoleRepository hrEmployeeRoleRepository;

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

        addHrCapabilities(userId, caps);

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

    private void addHrCapabilities(Long userId, Set<String> caps) {
        List<Long> employeeIds = hrEmployeeRepository.findByManaUserId(userId).stream()
                .filter(e -> e.getEmploymentStatus() == EmploymentStatus.ACTIVE
                        || e.getEmploymentStatus() == EmploymentStatus.ON_NOTICE)
                .map(HrEmployee::getId)
                .toList();
        if (employeeIds.isEmpty()) return;
        caps.add("HR_EMPLOYEE");
        for (HrEmployeeRole role : hrEmployeeRoleRepository.findByEmployeeIdInAndIsActiveTrue(employeeIds)) {
            if (role.getRole() == null) continue;
            switch (role.getRole()) {
                case HR_ADMIN -> caps.add("HR_ADMIN");
                case HR_MANAGER -> caps.add("HR_MANAGER");
                case MANAGER -> caps.add("HR_LINE_MANAGER");
                case EMPLOYEE -> { /* covered by HR_EMPLOYEE */ }
            }
        }
    }
}
