package com.manacommunity.api.slice.repository;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.repository.CommunityModuleRepository;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Who a stored permission reaches: rows are saved as {@code RolePermissionServiceImpl} saves them. */
class RolePermissionScopeTest extends BaseRepositoryTest {

    // Belongs to no module, so that only the lookup decides.
    private static final String KEY = "Scope Test Permission";

    @Autowired RolePermissionRepository rolePermissions;
    @Autowired TestEntityManager em;

    private PermissionCheckService service;
    private Community own, other;
    private AppUser member, neighbour, outsider;

    @BeforeEach
    void people() {
        LoggedInUserService signedIn = mock(LoggedInUserService.class);
        when(signedIn.resolve(any())).thenAnswer(i -> ((UserPrincipal) i.getArgument(0)).getUser());
        CommunityModuleRepository modules = mock(CommunityModuleRepository.class);
        when(modules.isModuleEnabled(anyLong(), anyString())).thenReturn(true);
        service = new PermissionCheckService(rolePermissions, modules, signedIn);

        own = em.persist(Community.builder().name("Own").type("APARTMENT").active(true).build());
        other = em.persist(Community.builder().name("Other").type("APARTMENT").active(true).build());
        member = user("member", own);
        neighbour = user("neighbour", own);
        outsider = user("outsider", other);
    }

    @Test
    void aPersonalGrantReachesOnlyThatPerson() {
        em.persist(RolePermission.builder().role("MEMBER").user(member).permissionKey(KEY).build());
        assertThat(allowed(member)).isTrue();
        assertThat(allowed(neighbour)).isFalse();
        assertThat(allowed(outsider)).isFalse();
    }

    @Test
    void aSocietysRoleSettingsStayInThatSociety() {
        grant(role(own.getId()), KEY);
        assertThat(allowed(neighbour)).isTrue();
        assertThat(allowed(outsider)).isFalse();
    }

    @Test
    void aSocietysRoleSettingsReplaceTheGlobalOnes() {
        grant(role(null), KEY);
        assertThat(allowed(neighbour)).isTrue();
        assertThat(allowed(outsider)).isTrue();

        grant(role(own.getId()), "Something Else");
        assertThat(allowed(neighbour)).isFalse();
        assertThat(allowed(outsider)).isTrue();
    }

    @Test
    void rowsWithoutARoleRecordCountAsGlobal() {
        em.persist(RolePermission.builder().role("Member").permissionKey(KEY).build());
        assertThat(allowed(neighbour)).isTrue();
        assertThat(allowed(outsider)).isTrue();
    }

    @Test
    void aRoleHeldInAnotherSocietyDoesNotFollowThePerson() {
        Role lead = em.persist(Role.builder().name("LEAD").permissions(new HashSet<>()).build());
        em.persist(RolePermission.builder().role("LEAD").roleEntity(lead).permissionKey(KEY).build());
        neighbour.setRole("LEAD");
        neighbour.setRoleEntity(lead);
        assertThat(allowed(neighbour)).isTrue();

        neighbour.rememberRoleCommunity();
        neighbour.setCommunity(other);
        assertThat(allowed(neighbour)).isFalse();
    }

    @Test
    void personalGrantsAreFoundOnlyForHoldersOfThatSocietysRole() {
        AppUser holder = holder("holder", own, role(own.getId()));
        AppUser elsewhere = holder("elsewhere", other, role(other.getId()));
        for (AppUser user : List.of(holder, elsewhere, neighbour)) {
            em.persist(RolePermission.builder().role("MEMBER").user(user).permissionKey(KEY).build());
        }
        em.flush();
        assertThat(rolePermissions.findPersonalGrantsOfHolders("member", own.getId()))
                .extracting(grant -> grant.getUser().getId()).containsExactly(holder.getId());
    }

    private AppUser holder(String name, Community community, Role role) {
        return em.persist(AppUser.builder().email(name + "@example.test").fullName(name).phone(name).passwordHash("x")
                .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("OTHER").role("MEMBER").userRoles(new HashSet<>(Set.of(role)))
                .community(community).build());
    }

    private boolean allowed(AppUser user) {
        em.flush();
        return service.hasAnyPermission(new UserPrincipal(user.getId(), user.getEmail(), null, List.of(), user), KEY);
    }

    private Role role(Long communityId) {
        return em.persist(Role.builder().name("MEMBER").communityId(communityId).permissions(new HashSet<>()).build());
    }

    private void grant(Role role, String key) {
        em.persist(RolePermission.builder().role("MEMBER").roleEntity(role).permissionKey(key).build());
    }

    private AppUser user(String name, Community community) {
        return em.persist(AppUser.builder().email(name + "@example.test").fullName(name).phone(name).passwordHash("x")
                .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("OTHER").role("MEMBER").userRoles(Set.of())
                .community(community).build());
    }
}
