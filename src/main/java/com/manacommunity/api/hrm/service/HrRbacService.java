package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.EmploymentType;
import com.manacommunity.api.user.model.AppUser;
import lombok.extern.slf4j.Slf4j;
import java.time.LocalDate;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class HrRbacService {

    private final HrEmployeeRoleRepository roleRepository;
    private final HrEmployeeRepository employeeRepository;

    @Transactional
    public HrEmployeeRole grantRole(Long orgId, Long employeeId, HrmRole role, Long grantedBy) {
        if (roleRepository.existsByOrganizationIdAndEmployeeIdAndRoleAndIsActiveTrue(orgId, employeeId, role)) {
            return roleRepository.findByOrganizationIdAndEmployeeIdAndRoleAndIsActiveTrue(orgId, employeeId, role).get();
        }
        HrEmployee employee = employeeRepository.findByIdAndOrganizationId(employeeId, orgId)
                .orElseThrow(() -> new IllegalArgumentException("Employee not found in org"));
        HrEmployeeRole hrRole = HrEmployeeRole.builder()
                .organizationId(orgId)
                .employee(employee)
                .role(role)
                .grantedBy(grantedBy)
                .isActive(true)
                .build();
        return roleRepository.save(hrRole);
    }

    /**
     * Makes this person the organisation's HR admin while it has none, adding them as an employee when needed.
     * Every later role is given by an HR admin or HR manager.
     */
    @Transactional
    public HrEmployeeRole appointFirstAdmin(HrOrganization org, AppUser person, Long appointedByUserId) {
        if (hasOtherAdmin(org.getId(), null)) {
            throw new IllegalStateException("This organisation already has an HR admin, who can give out roles.");
        }
        HrEmployee employee = employeeRepository.findByOrganizationIdAndManaUserId(org.getId(), person.getId())
                .orElseGet(() -> employeeRepository.save(newEmployee(org, person, appointedByUserId)));
        if (!isWorking(employee)) {
            throw new IllegalStateException("That person no longer works in this organisation.");
        }
        log.info("[HRM] User {} made employee {} the first HR admin of organisation {}",
                appointedByUserId, employee.getId(), org.getId());
        return grantRole(org.getId(), employee.getId(), HrmRole.HR_ADMIN, null);
    }

    private HrEmployee newEmployee(HrOrganization org, AppUser person, Long createdBy) {
        long number = employeeRepository.countByOrganizationId(org.getId()) + 1;
        while (employeeRepository.existsByOrganizationIdAndEmployeeCode(org.getId(), code(number))) number++;
        String name = person.getFullName() == null || person.getFullName().isBlank() ? "HR admin" : person.getFullName().trim();
        String[] parts = name.split("\\s+", 2);
        return HrEmployee.builder()
                .organization(org)
                .manaUserId(person.getId())
                .employeeCode(code(number))
                .firstName(shortened(parts[0]))
                .lastName(parts.length > 1 ? shortened(parts[1]) : null)
                .employmentType(EmploymentType.FULL_TIME)
                .joiningDate(LocalDate.now())
                .createdBy(createdBy)
                .updatedBy(createdBy)
                .build();
    }

    private static String code(long number) {
        return "EMP-" + String.format("%04d", number);
    }

    private static String shortened(String name) {
        return name.length() > 100 ? name.substring(0, 100) : name;
    }

    private static boolean isWorking(HrEmployee employee) {
        return employee.getEmploymentStatus() == EmploymentStatus.ACTIVE
                || employee.getEmploymentStatus() == EmploymentStatus.ON_NOTICE;
    }

    /** Whether someone still working here is an HR admin, leaving out one role assignment. */
    private boolean hasOtherAdmin(Long orgId, Long exceptRoleId) {
        return roleRepository.findByOrganizationIdAndIsActiveTrue(orgId).stream()
                .anyMatch(r -> r.getRole() == HrmRole.HR_ADMIN && !r.getId().equals(exceptRoleId) && isWorking(r.getEmployee()));
    }

    @Transactional(readOnly = true)
    public HrmRole roleOf(Long orgId, Long roleId) {
        return assignment(orgId, roleId).getRole();
    }

    private HrEmployeeRole assignment(Long orgId, Long roleId) {
        return roleRepository.findById(roleId)
                .filter(r -> r.getOrganizationId().equals(orgId))
                .orElseThrow(() -> new IllegalArgumentException("Role assignment not found"));
    }

    @Transactional
    public void revokeRole(Long orgId, Long roleId) {
        HrEmployeeRole role = assignment(orgId, roleId);
        if (role.getRole() == HrmRole.HR_ADMIN && Boolean.TRUE.equals(role.getIsActive()) && !hasOtherAdmin(orgId, roleId)) {
            throw new IllegalStateException("This is the organisation's only HR admin. Make someone else an HR admin first.");
        }
        role.setIsActive(false);
        roleRepository.save(role);
    }

    public List<HrEmployeeRole> getRoles(Long orgId, Long employeeId) {
        return roleRepository.findByOrganizationIdAndEmployeeIdAndIsActiveTrue(orgId, employeeId);
    }

    public boolean hasRole(Long orgId, Long employeeId, HrmRole role) {
        return roleRepository.existsByOrganizationIdAndEmployeeIdAndRoleAndIsActiveTrue(orgId, employeeId, role);
    }

    public List<HrEmployeeRole> getAllRoleAssignments(Long orgId) {
        return roleRepository.findByOrganizationIdAndIsActiveTrue(orgId);
    }
}
