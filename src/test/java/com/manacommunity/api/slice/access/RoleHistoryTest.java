package com.manacommunity.api.slice.access;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.rbac.history.RoleChange.Kind;
import com.manacommunity.api.rbac.history.RoleChangeRepository;
import com.manacommunity.api.rbac.history.RoleChangeResponse;
import com.manacommunity.api.rbac.history.RoleHistoryService;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.repository.RoleRepository;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.impl.RolePermissionServiceImpl;
import com.manacommunity.api.service.impl.RoleServiceImpl;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Every change to a role leaves a record that says who made it and exactly what changed. */
class RoleHistoryTest extends BaseRepositoryTest {

    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired AppUserRepository users;
    @Autowired RoleChangeRepository changes;
    @Autowired TestEntityManager em;

    private RoleHistoryService history;
    private RolePermissionServiceImpl permissions;
    private RoleServiceImpl roles;
    private Community own;
    private Community other;
    private AppUser admin;
    private AppUser member;
    private long nextPhone = 9_100_000_000L;

    @BeforeEach
    void setUp() {
        history = new RoleHistoryService(changes, users);
        permissions = new RolePermissionServiceImpl(roleRepository, rolePermissionRepository, users, mock(AuditService.class), history);
        roles = new RoleServiceImpl();
        ReflectionTestUtils.setField(roles, "roleRepo", roleRepository);
        ReflectionTestUtils.setField(roles, "roleHistory", history);
        own = em.persist(Community.builder().name("Own").type("APARTMENT").active(true).build());
        other = em.persist(Community.builder().name("Other").type("APARTMENT").active(true).build());
        admin = person("Asha Rao", "COMMUNITY_ADMIN", own);
        member = person("Ravi Kumar", "MEMBER", own);
        signIn(admin);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aNewRoleAndItsPermissionsAreRecordedNewestFirst() {
        roles.createRole("Gardener", own.getId());
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Feed", "View Gate"));
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Gate", "Manage Gate"));

        List<RoleChangeResponse> found = all(own);
        assertThat(found).extracting(RoleChangeResponse::kind)
                .containsExactly(Kind.PERMISSIONS_CHANGED, Kind.PERMISSIONS_CHANGED, Kind.ROLE_CREATED);
        assertThat(found).allSatisfy(change -> {
            assertThat(change.role()).isEqualTo("GARDENER");
            assertThat(change.changedBy()).isEqualTo("Asha Rao");
            assertThat(change.changedAt()).isNotNull();
        });
        assertThat(found.get(0).added()).containsExactly("Manage Gate");
        assertThat(found.get(0).removed()).containsExactly("View Feed");
        assertThat(found.get(1).added()).containsExactly("View Feed", "View Gate");
    }

    @Test
    void savingTheSamePermissionsAgainLeavesNoRecord() {
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Feed"));
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Feed", "View Feed"));
        assertThat(all(own)).hasSize(1);
    }

    @Test
    void changingASharedRoleForTheFirstTimeIsComparedWithTheSharedSettings() {
        permissions.updateRolePermissions("GARDENER", null, List.of("View Feed"));
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Feed", "View Gate"));

        assertThat(all(own)).singleElement().satisfies(change -> {
            assertThat(change.added()).containsExactly("View Gate");
            assertThat(change.removed()).isEmpty();
        });
    }

    @Test
    void goingBackToTheSharedSettingsSaysWhatThatChanged() {
        permissions.updateRolePermissions("GARDENER", null, List.of("View Feed"));
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Gate"));
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of());

        RoleChangeResponse reset = all(own).get(0);
        assertThat(reset.kind()).isEqualTo(Kind.PERMISSIONS_RESET);
        assertThat(reset.added()).containsExactly("View Feed");
        assertThat(reset.removed()).containsExactly("View Gate");
    }

    @Test
    void aDeletedRoleKeepsItsRecordAndWhatItAllowed() {
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Feed"));
        permissions.deleteRole("GARDENER", own.getId());

        RoleChangeResponse deleted = all(own).get(0);
        assertThat(deleted.kind()).isEqualTo(Kind.ROLE_DELETED);
        assertThat(deleted.removed()).containsExactly("View Feed");
    }

    @Test
    void aPersonsNewRolesAreRecordedWithoutTheOneEveryoneHas() {
        permissions.rolesReassigned(member.getId(), "MEMBER, USER", "TREASURER, USER");

        assertThat(all(own)).singleElement().satisfies(change -> {
            assertThat(change.kind()).isEqualTo(Kind.PERSON_ROLES_CHANGED);
            assertThat(change.personName()).isEqualTo("Ravi Kumar");
            assertThat(change.added()).containsExactly("TREASURER");
            assertThat(change.removed()).containsExactly("MEMBER");
        });
    }

    @Test
    void permissionsGivenToOnePersonAndLostWithNewRolesAreRecorded() {
        permissions.updateUserPermissions(member.getId(), "MEMBER", List.of("Manage Gate"), own.getId());
        em.flush();
        permissions.rolesReassigned(member.getId(), "MEMBER", "TREASURER");

        List<RoleChangeResponse> found = all(own);
        assertThat(found).extracting(RoleChangeResponse::kind).containsExactlyInAnyOrder(
                Kind.PERSON_PERMISSIONS_CHANGED, Kind.PERSON_ROLES_CHANGED, Kind.PERSON_PERMISSIONS_CHANGED);
        assertThat(found.get(2).added()).containsExactly("Manage Gate");
        assertThat(found).anySatisfy(change -> assertThat(change.removed()).containsExactly("Manage Gate"));
    }

    @Test
    void aSocietySeesOnlyItsOwnHistoryAndThePlatformOnlyTheTemplates() {
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Feed"));
        permissions.updateRolePermissions("PLUMBER", other.getId(), List.of("View Feed"));
        permissions.updateRolePermissions("PAINTER", null, List.of("View Feed"));

        assertThat(all(own)).extracting(RoleChangeResponse::role).containsExactly("GARDENER");
        assertThat(all(other)).extracting(RoleChangeResponse::role).containsExactly("PLUMBER");
        assertThat(history.list(null, null, null, 0, 25).content()).extracting(RoleChangeResponse::role).containsExactly("PAINTER");
    }

    @Test
    void theHistoryOfARoleIncludesWhoWasGivenIt() {
        permissions.updateRolePermissions("TREASURER", own.getId(), List.of("View Feed"));
        permissions.updateRolePermissions("ASSISTANT TREASURER", own.getId(), List.of("View Feed"));
        permissions.rolesReassigned(member.getId(), "MEMBER", "TREASURER");
        AppUser someoneElse = person("Mina Shah", "MEMBER", own);
        permissions.rolesReassigned(someoneElse.getId(), "MEMBER", "ASSISTANT TREASURER");

        List<RoleChangeResponse> found = history.list(own.getId(), "treasurer", null, 0, 25).content();
        assertThat(found).extracting(RoleChangeResponse::kind).containsExactly(Kind.PERSON_ROLES_CHANGED, Kind.PERMISSIONS_CHANGED);
        assertThat(history.list(own.getId(), null, someoneElse.getId(), 0, 25).content())
                .singleElement().satisfies(change -> assertThat(change.personName()).isEqualTo("Mina Shah"));
    }

    @Test
    void aSocietyIsNotToldWhichPlatformAdministratorMadeAChange() {
        signIn(person("Platform Person", "SUPER_ADMIN", other));
        permissions.rolesReassigned(member.getId(), "MEMBER", "TREASURER");
        permissions.updateRolePermissions("PAINTER", null, List.of("View Feed"));

        assertThat(all(own).get(0).changedBy()).isEqualTo("Platform administrator");
        assertThat(history.list(null, null, null, 0, 25).content().get(0).changedBy()).isEqualTo("Platform Person");
    }

    @Test
    void aPageHoldsAtMostAHundred() {
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of("View Feed"));
        assertThat(history.list(own.getId(), null, null, -1, 5000)).satisfies(page -> {
            assertThat(page.page()).isZero();
            assertThat(page.size()).isEqualTo(100);
            assertThat(page.totalElements()).isEqualTo(1);
        });
    }

    private List<RoleChangeResponse> all(Community community) {
        em.flush();
        return history.list(community.getId(), null, null, 0, 25).content();
    }

    private AppUser person(String name, String role, Community community) {
        AppUser user = TestDataBuilder.appUser(null, name.replace(' ', '.') + "@example.test", role);
        user.setFullName(name);
        user.setCommunity(community);
        user.setPhone(String.valueOf(nextPhone++));
        user.setUserRoles(new HashSet<Role>());
        return em.persist(user);
    }

    private static void signIn(AppUser user) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(user.getId(), user.getEmail(), null, List.of(), user), null, List.of()));
    }
}
