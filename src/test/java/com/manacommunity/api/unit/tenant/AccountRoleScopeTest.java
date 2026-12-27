package com.manacommunity.api.unit.tenant;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.repository.RoleRepository;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.service.impl.RolePermissionServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** An account's roles stay in the society they were granted in, however the account moves. */
class AccountRoleScopeTest {

    private static final Long HOME = 101L;
    private static final Long OTHER = 202L;

    @Test
    void movingAnAccountLeavesItsStaffRolesBehind() {
        AppUser user = admin();
        assertThat(user.hasRole("ADMIN")).isTrue();

        moveTo(user, OTHER);

        assertThat(user.hasRole("ADMIN")).isFalse();
        assertThat(user.getRole()).isEqualTo("USER");
        assertThat(user.effectiveUserRoles()).extracting(Role::getName).containsExactly("USER");
        // Nothing is lost: the stored roles are untouched, and come back with the account.
        assertThat(user.accountRole()).isEqualTo("ADMIN, USER");

        moveTo(user, HOME);

        assertThat(user.hasRole("ADMIN")).isTrue();
    }

    @Test
    void aRoleGrantedForTheOtherSocietyStillCounts() {
        AppUser user = admin();
        user.getUserRoles().add(Role.builder().id(9L).name("VENDOR").communityId(OTHER).build());
        user.setRole("ADMIN, USER, VENDOR");

        moveTo(user, OTHER);

        assertThat(user.hasRole("VENDOR")).isTrue();
        assertThat(user.hasRole("ADMIN")).isFalse();
    }

    @Test
    void theSuperAdministratorIsOneEverywhere() {
        AppUser user = admin();
        user.setRole("SUPER_ADMIN");

        moveTo(user, OTHER);

        assertThat(user.hasRole("SUPER_ADMIN")).isTrue();
    }

    @Test
    void permissionsOutsideTheRoleSocietyComeFromTheRolesHeldThere() {
        AppUser user = admin();
        CommunityMembershipService memberships = mock(CommunityMembershipService.class);
        when(memberships.resolveRolesForCommunity(user, OTHER)).thenReturn(List.of("TENANT"));
        RolePermissionRepository permissions = mock(RolePermissionRepository.class);
        RolePermissionServiceImpl service = new RolePermissionServiceImpl(
                mock(RoleRepository.class), permissions, mock(AppUserRepository.class), mock(AuditService.class),
                mock(com.manacommunity.api.rbac.history.RoleHistoryService.class));
        service.setMembershipService(memberships);

        // Header-selected, so the account has not moved; and moved there for good.
        List<String> visiting = service.getEffectivePermissionsForUser(user, OTHER);
        moveTo(user, OTHER);
        List<String> moved = service.getEffectivePermissionsForUser(user, OTHER);
        List<String> atHome = service.getEffectivePermissionsForUser(user, HOME);

        assertThat(atHome).containsAll(
                com.manacommunity.api.constants.PermissionConstants.getPermissionsForRole("ADMIN"));
        Set<String> adminOnly = new LinkedHashSet<>(atHome);
        adminOnly.removeAll(moved);
        assertThat(adminOnly).isNotEmpty();
        assertThat(visiting).containsExactlyInAnyOrderElementsOf(moved);
    }

    private static AppUser admin() {
        AppUser user = AppUser.builder().id(42L).email("a@example.com").role("ADMIN, USER")
                .community(society(HOME)).build();
        user.getUserRoles().add(Role.builder().id(1L).name("ADMIN").communityId(HOME).build());
        user.getUserRoles().add(Role.builder().id(2L).name("USER").build());
        return user;
    }

    private static void moveTo(AppUser user, Long communityId) {
        user.rememberRoleCommunity();
        user.setCommunity(society(communityId));
    }

    private static Community society(Long id) {
        return Community.builder().id(id).name("Society " + id).build();
    }
}
