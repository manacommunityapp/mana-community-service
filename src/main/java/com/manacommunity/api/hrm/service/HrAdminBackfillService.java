package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Ensures every existing HR organisation has an active working HR_ADMIN.
 * Organisations created before creator-appointment was introduced (or whose
 * only HR admin has left) receive an administrator automatically.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HrAdminBackfillService {

    private static final Set<String> SOCIETY_ADMIN_ROLES = Set.of(
            "COMMUNITY_ADMIN", "ROLE_COMMUNITY_ADMIN",
            "SOCIETY_ADMIN", "ROLE_SOCIETY_ADMIN",
            "ADMIN", "ROLE_ADMIN"
    );
    private static final Set<String> SYSTEM_ADMIN_ROLES = Set.of(
            "SUPER_ADMIN", "ROLE_SUPER_ADMIN"
    );
    private static final List<EmploymentStatus> WORKING_STATUSES = List.of(
            EmploymentStatus.ACTIVE, EmploymentStatus.ON_NOTICE
    );

    private final HrOrganizationRepository organizationRepository;
    private final HrEmployeeRepository employeeRepository;
    private final HrEmployeeRoleRepository roleRepository;
    private final AppUserRepository userRepository;
    private final HrRbacService rbacService;

    @Transactional
    public int appointMissingAdmins() {
        List<HrOrganization> organizations = organizationRepository.findAll().stream()
                .sorted(Comparator.comparing(HrOrganization::getId, Comparator.nullsLast(Long::compareTo)))
                .toList();
        int appointed = 0;
        for (HrOrganization org : organizations) {
            if (ensureOrgHasAdmin(org)) {
                appointed++;
            }
        }
        return appointed;
    }

    private boolean ensureOrgHasAdmin(HrOrganization org) {
        List<HrEmployeeRole> activeRoles = roleRepository.findByOrganizationIdAndIsActiveTrue(org.getId());
        boolean hasWorkingAdmin = activeRoles.stream()
                .anyMatch(r -> r.getRole() == HrmRole.HR_ADMIN
                        && r.getEmployee() != null
                        && r.getEmployee().getEmploymentStatus().isWorking());
        if (hasWorkingAdmin) {
            return false;
        }

        List<HrEmployee> workingEmployees = employeeRepository
                .findByOrganizationIdAndEmploymentStatusIn(org.getId(), WORKING_STATUSES);
        if (!workingEmployees.isEmpty()) {
            HrEmployee chosen = selectWorkingCandidate(org, workingEmployees, activeRoles);
            rbacService.grantRole(org.getId(), chosen.getId(), HrmRole.HR_ADMIN, null);
            log.info("[HRM] Appointed existing employee {} (user {}) as HR_ADMIN for organisation {}",
                    chosen.getId(), chosen.getManaUserId(), org.getId());
            return true;
        }

        if (org.getCommunityId() == null) {
            return false;
        }

        Set<Long> existingMemberUserIds = employeeRepository.findByOrganizationId(org.getId(), Pageable.unpaged())
                .getContent().stream()
                .map(HrEmployee::getManaUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Optional<AppUser> adminUser = userRepository.findByCommunityIdAndIsActiveTrue(org.getCommunityId()).stream()
                .filter(u -> u.getId() != null && !existingMemberUserIds.contains(u.getId()))
                .filter(u -> userAdminPriority(u, org.getCommunityId()) < 2)
                .min(Comparator.<AppUser>comparingInt(u -> userAdminPriority(u, org.getCommunityId()))
                        .thenComparing(AppUser::getId, Comparator.nullsLast(Long::compareTo)));

        if (adminUser.isPresent()) {
            rbacService.appointFirstAdmin(org, adminUser.get(), adminUser.get().getId());
            return true;
        }

        return false;
    }

    private HrEmployee selectWorkingCandidate(
            HrOrganization org,
            List<HrEmployee> workingEmployees,
            List<HrEmployeeRole> activeRoles
    ) {
        Set<Long> hrManagerEmployeeIds = activeRoles.stream()
                .filter(r -> r.getRole() == HrmRole.HR_MANAGER && r.getEmployee() != null)
                .map(r -> r.getEmployee().getId())
                .collect(Collectors.toSet());

        List<Long> userIds = workingEmployees.stream()
                .map(HrEmployee::getManaUserId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, AppUser> usersById = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(userIds).stream()
                        .collect(Collectors.toMap(AppUser::getId, u -> u, (a, b) -> a));

        return workingEmployees.stream()
                .min(Comparator.<HrEmployee>comparingInt(e -> {
                    AppUser user = e.getManaUserId() == null ? null : usersById.get(e.getManaUserId());
                    if (user != null && Boolean.TRUE.equals(user.getIsActive())
                            && userAdminPriority(user, org.getCommunityId()) < 2) {
                        return 0;
                    }
                    if (hrManagerEmployeeIds.contains(e.getId())) {
                        return 1;
                    }
                    return 2;
                }).thenComparing(HrEmployee::getId, Comparator.nullsLast(Long::compareTo)))
                .orElseThrow();
    }

    private static int userAdminPriority(AppUser user, Long communityId) {
        Set<String> permanentRoles = permanentRolesIn(user, communityId);
        if (permanentRoles.stream().anyMatch(SOCIETY_ADMIN_ROLES::contains)) {
            return 0;
        }
        if (permanentRoles.stream().anyMatch(SYSTEM_ADMIN_ROLES::contains)) {
            return 1;
        }
        return 2;
    }

    private static Set<String> permanentRolesIn(AppUser user, Long communityId) {
        String resolved = communityId != null ? user.rolesIn(communityId) : user.getRole();
        if (resolved == null || resolved.isBlank()) {
            return Set.of();
        }
        Set<String> temporary = communityId != null
                ? new HashSet<>(user.temporaryRolesIn(communityId))
                : Set.of();
        return Arrays.stream(resolved.split(","))
                .map(String::trim)
                .map(s -> s.toUpperCase(Locale.ROOT))
                .filter(s -> !s.isEmpty() && !temporary.contains(s))
                .collect(Collectors.toSet());
    }
}
