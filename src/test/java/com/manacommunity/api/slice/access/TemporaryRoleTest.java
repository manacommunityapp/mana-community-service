package com.manacommunity.api.slice.access;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.rbac.SocietyRoles;
import com.manacommunity.api.rbac.history.RoleChange.Kind;
import com.manacommunity.api.rbac.history.RoleChangeRepository;
import com.manacommunity.api.rbac.history.RoleChangeResponse;
import com.manacommunity.api.rbac.history.RoleHistoryService;
import com.manacommunity.api.rbac.temporary.TemporaryRole;
import com.manacommunity.api.rbac.temporary.TemporaryRoleJob;
import com.manacommunity.api.rbac.temporary.TemporaryRoleRepository;
import com.manacommunity.api.rbac.temporary.TemporaryRoleResponse;
import com.manacommunity.api.rbac.temporary.TemporaryRoleService;
import com.manacommunity.api.repository.CommunityModuleRepository;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.repository.RoleRepository;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.service.impl.RolePermissionServiceImpl;
import com.manacommunity.api.service.impl.RoleServiceImpl;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.RoleAssignmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A role held until a date: what it adds while it lasts, and that nothing of it is left afterwards. */
class TemporaryRoleTest extends BaseRepositoryTest {

    private static final String WATER = "Water Lawn";

    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository permissionRows;
    @Autowired CommunityModuleRepository modules;
    @Autowired AppUserRepository users;
    @Autowired RoleChangeRepository changes;
    @Autowired TemporaryRoleRepository grants;
    @Autowired TestEntityManager em;

    private final List<ResidentNoticeRequested> notices = new ArrayList<>();
    private final LocalDate today = LocalDate.now();
    private RoleHistoryService history;
    private RolePermissionServiceImpl permissions;
    private RoleAssignmentService assignment;
    private TemporaryRoleService temporaryRoles;
    private TemporaryRoleJob job;
    private Community own;
    private Community other;
    private AppUser admin;
    private AppUser member;
    private long nextPhone = 9_300_000_000L;

    @BeforeEach
    void setUp() {
        history = new RoleHistoryService(changes, users);
        permissions = new RolePermissionServiceImpl(roleRepository, permissionRows, users, mock(AuditService.class), history);
        RoleServiceImpl roles = new RoleServiceImpl();
        ReflectionTestUtils.setField(roles, "roleRepo", roleRepository);
        ReflectionTestUtils.setField(roles, "roleHistory", history);
        assignment = new RoleAssignmentService(users, roles, permissions, grants);
        temporaryRoles = new TemporaryRoleService(grants, users, permissionRows,
                new SocietyRoles(users, permissions, event -> notices.add((ResidentNoticeRequested) event)), assignment, history);
        job = new TemporaryRoleJob(grants, temporaryRoles);
        own = em.persist(Community.builder().name("Own").type("APARTMENT").active(true).build());
        other = em.persist(Community.builder().name("Other").type("APARTMENT").active(true).build());
        admin = person("Asha Rao", "COMMUNITY_ADMIN", own);
        member = person("Ravi Kumar", "MEMBER", own);
        roles.createRole("Gardener", own.getId());
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of(WATER));
    }

    @Test
    void itAddsToTheAccountWhileItLastsAndChangesNothingStored() {
        permissions.updateUserPermissions(member.getId(), "MEMBER", List.of("View Gate"), own.getId());
        give("gardener", null, today.plusDays(10));

        AppUser now = fresh(member);
        assertThat(now.hasRole("GARDENER")).isTrue();
        assertThat(now.hasRole("MEMBER")).isTrue();
        assertThat(now.accountRole()).isEqualTo("MEMBER");
        assertThat(now.permanentRole()).isEqualTo("MEMBER");
        assertThat(now.rolesIn(other.getId())).doesNotContain("GARDENER");
        assertThat(permissions.getEffectivePermissionsForUser(now)).as("own permissions stay, the role's come on top")
                .containsExactlyInAnyOrder("View Gate", WATER);
        assertThat(mayWater(now)).isTrue();
        assertThat(users.findActiveStaffToAlert(own.getId(), "Gardener")).containsExactly(now);
        assertThat(users.findByCommunityIdAndUserRoleName(own.getId(), "GARDENER")).containsExactly(now);
        assertThat(users.findActiveStaffToAlert(other.getId(), "GARDENER")).isEmpty();

        runOut();
        AppUser after = fresh(member);
        assertThat(after.getRole()).as("ends by itself, before anything has recorded it").isEqualTo("MEMBER");
        assertThat(permissions.getEffectivePermissionsForUser(after)).containsExactly("View Gate");
        assertThat(mayWater(after)).isFalse();
        assertThat(users.findActiveStaffToAlert(own.getId(), "GARDENER")).isEmpty();
        assertThat(users.findByCommunityIdAndUserRoleName(own.getId(), "GARDENER")).isEmpty();
        assertThat(temporaryRoles.inSociety(admin)).isEmpty();
    }

    @Test
    void someoneWithoutOwnPermissionsGetsTheirRolesAndThisOne() {
        permissions.updateRolePermissions("MEMBER", own.getId(), List.of("View Feed"));
        give("GARDENER", null, today);
        assertThat(permissions.getEffectivePermissionsForUser(fresh(member))).containsExactlyInAnyOrder("View Feed", WATER);
        assertThat(mayWater(fresh(member))).isTrue();
    }

    @Test
    void itDoesNotApplyBeforeItsFirstDay() {
        TemporaryRoleResponse given = give("GARDENER", today.plusDays(2), today.plusDays(9));
        assertThat(given.started()).isFalse();
        assertThat(given.from()).isEqualTo(today.plusDays(2));
        assertThat(given.until()).isEqualTo(today.plusDays(9));
        assertThat(fresh(member).hasRole("GARDENER")).isFalse();
        assertThat(users.findActiveStaffToAlert(own.getId(), "GARDENER")).isEmpty();
        assertThat(notices).singleElement().satisfies(n -> assertThat(n.body()).startsWith("You will have the role Gardener from "));
    }

    @Test
    void savingTheAccountNeitherStoresNorLosesIt() {
        give("GARDENER", null, today.plusDays(5));
        AppUser loaded = fresh(member);
        loaded.setFullName("Ravi K");
        em.flush();
        em.clear();
        // An account built elsewhere knows nothing of it, and saving that must not touch it either.
        AppUser detached = fresh(member);
        em.clear();
        detached.setTemporaryRoles(new HashSet<>());
        users.saveAndFlush(detached);
        AppUser again = fresh(member);
        assertThat(again.accountRole()).isEqualTo("MEMBER");
        assertThat(again.hasRole("GARDENER")).isTrue();
    }

    @Test
    void appointedUnknownAndHeldRolesAreRefusedAndSoAreImpossibleDates() {
        for (String role : List.of("COMMUNITY_ADMIN", "ADMIN", "SUPER_ADMIN", "MEMBER", "USER", "VENDOR", "NO_SUCH", "GARDENER,ADMIN", "")) {
            assertThatThrownBy(() -> give(role, null, today.plusDays(1))).as(role).isInstanceOf(InvalidInputException.class);
        }
        assertThatThrownBy(() -> give("GARDENER", null, null)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> give("GARDENER", null, today.minusDays(1))).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> give("GARDENER", today.minusDays(1), today)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> give("GARDENER", today.plusDays(3), today.plusDays(2))).isInstanceOf(InvalidInputException.class);
        assertThat(grants.count()).isZero();

        assignment.assign(admin, fresh(member), List.of("MEMBER", "GARDENER"));
        assertThatThrownBy(() -> give("GARDENER", null, today.plusDays(1))).as("held for good").isInstanceOf(InvalidInputException.class);
    }

    @Test
    void theEndCanBeMovedAndTheRoleEndedEarly() {
        Long id = give("GARDENER", null, today.plusDays(5)).id();
        assertThatThrownBy(() -> give("GARDENER", null, today.plusDays(8))).as("one at a time").isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> temporaryRoles.changeEnd(admin, id, today.minusDays(1))).isInstanceOf(InvalidInputException.class);
        assertThat(temporaryRoles.changeEnd(admin, id, today.plusDays(30)).until()).isEqualTo(today.plusDays(30));

        temporaryRoles.end(admin, id);
        assertThat(fresh(member).hasRole("GARDENER")).isFalse();
        assertThatThrownBy(() -> temporaryRoles.changeEnd(admin, id, today.plusDays(1))).isInstanceOf(ResourceNotFoundException.class);
        assertThat(history()).extracting(RoleChangeResponse::kind)
                .containsExactly(Kind.TEMPORARY_ROLE_ENDED, Kind.TEMPORARY_ROLE_CHANGED, Kind.TEMPORARY_ROLE_GIVEN);
        assertThat(history()).extracting(RoleChangeResponse::until).containsExactly(null, today.plusDays(30), today.plusDays(5));
        assertThat(give("GARDENER", null, today.plusDays(2)).id()).as("and given again").isNotEqualTo(id);
    }

    @Test
    void keepingItAddsItToTheAccountAndItNoLongerEnds() {
        Long id = give("GARDENER", null, today.plusDays(5)).id();
        temporaryRoles.makePermanent(admin, id);
        AppUser now = fresh(member);
        assertThat(now.accountRole()).contains("GARDENER", "MEMBER");
        assertThat(now.getTemporaryRoles()).isEmpty();
        assertThat(temporaryRoles.inSociety(admin)).isEmpty();
        runOut();
        job.run();
        assertThat(fresh(member).hasRole("GARDENER")).isTrue();
    }

    @Test
    void givingTheRoleForGoodElsewhereAlsoStopsItEnding() {
        give("GARDENER", null, today.plusDays(5));
        assignment.assign(admin, fresh(member), List.of("MEMBER", "GARDENER"));
        assertThat(grants.findAll()).singleElement().extracting(TemporaryRole::getClosedAt).isNotNull();
        assertThat(fresh(member).getRole()).contains("GARDENER");
    }

    @Test
    void anotherChangeOfRolesLeavesItRunning() {
        give("GARDENER", null, today.plusDays(5));
        assignment.assign(admin, fresh(member), List.of("OWNER"));
        AppUser now = fresh(member);
        assertThat(now.accountRole()).contains("OWNER").doesNotContain("GARDENER");
        assertThat(now.hasRole("GARDENER")).isTrue();
    }

    @Test
    void peopleAreRemindedOnceAndToldWhenItIsOver() {
        AppUser second = person("Second Admin", "COMMUNITY_ADMIN", own);
        Long id = give("GARDENER", null, today.plusDays(10)).id();
        notices.clear();
        job.run();
        assertThat(notices).as("too early").isEmpty();

        moveEnd(id, today.plusDays(3).atStartOfDay());
        job.run();
        job.run();
        assertThat(notices).extracting(ResidentNoticeRequested::userId).containsExactly(member.getId(), admin.getId(), second.getId());
        String day = SocietyRoles.words(today.plusDays(2));
        assertThat(notices).extracting(ResidentNoticeRequested::body)
                .startsWith("Your role Gardener ends after " + day + ".", "Ravi Kumar's role Gardener ends after " + day + ".");
        notices.clear();

        runOut();
        job.run();
        job.run();
        assertThat(notices).extracting(ResidentNoticeRequested::userId).containsExactly(member.getId(), admin.getId(), second.getId());
        assertThat(history()).filteredOn(c -> c.kind() == Kind.TEMPORARY_ROLE_EXPIRED).singleElement().satisfies(c -> {
            assertThat(c.role()).isEqualTo("GARDENER");
            assertThat(c.personName()).isEqualTo("Ravi Kumar");
            assertThat(c.changedBy()).isNull();
        });
    }

    @Test
    void aShortOneNeedsNoReminderAndOneThatRanOutCanBeGivenAgainBeforeItIsRecorded() {
        give("GARDENER", null, today.plusDays(1));
        notices.clear();
        job.run();
        assertThat(notices).isEmpty();
        runOut();
        give("GARDENER", null, today.plusDays(4));
        assertThat(fresh(member).hasRole("GARDENER")).isTrue();
        assertThat(history()).extracting(RoleChangeResponse::kind)
                .contains(Kind.TEMPORARY_ROLE_EXPIRED);
    }

    @Test
    void anotherSocietySeesAndChangesNothing() {
        Long id = give("GARDENER", null, today.plusDays(5)).id();
        AppUser stranger = person("Stranger", "COMMUNITY_ADMIN", other);
        assertThat(temporaryRoles.inSociety(stranger)).isEmpty();
        assertThatThrownBy(() -> temporaryRoles.give(stranger, member.getId(), "GARDENER", null, today)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> temporaryRoles.changeEnd(stranger, id, today)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> temporaryRoles.end(stranger, id)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> temporaryRoles.makePermanent(stranger, id)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(temporaryRoles.mine(member)).singleElement().satisfies(mine -> assertThat(mine.role()).isEqualTo("GARDENER"));
        assertThat(temporaryRoles.mine(stranger)).isEmpty();
    }

    @Test
    void aRoleSomeoneHoldsForAWhileCannotBeDeleted() {
        Long id = give("GARDENER", null, today.plusDays(5)).id();
        assertThatThrownBy(() -> permissions.deleteRole("GARDENER", own.getId())).isInstanceOf(InvalidInputException.class);
        temporaryRoles.end(admin, id);
        em.flush();
        permissions.deleteRole("GARDENER", own.getId());
        assertThat(roleRepository.findByNameIgnoreCaseAndCommunityId("GARDENER", own.getId())).isEmpty();
    }

    private TemporaryRoleResponse give(String role, LocalDate from, LocalDate until) {
        TemporaryRoleResponse given = temporaryRoles.give(admin, member.getId(), role, from, until);
        em.flush();
        return given;
    }

    private void runOut() {
        em.flush();
        em.getEntityManager().createQuery("UPDATE TemporaryRole t SET t.startsAt = :start, t.endsAt = :end")
                .setParameter("start", LocalDateTime.now().minusDays(9)).setParameter("end", LocalDateTime.now().minusSeconds(1)).executeUpdate();
        em.clear();
    }

    private void moveEnd(Long id, LocalDateTime end) {
        em.flush();
        em.getEntityManager().createQuery("UPDATE TemporaryRole t SET t.endsAt = :end WHERE t.id = :id")
                .setParameter("end", end).setParameter("id", id).executeUpdate();
        em.clear();
    }

    private boolean mayWater(AppUser person) {
        LoggedInUserService signedIn = mock(LoggedInUserService.class);
        when(signedIn.resolve(any())).thenReturn(person);
        return new PermissionCheckService(permissionRows, modules, signedIn).hasAnyPermission(null, WATER);
    }

    private List<RoleChangeResponse> history() {
        return history.list(own.getId(), null, member.getId(), 0, 25).content();
    }

    private AppUser fresh(AppUser person) {
        em.flush();
        em.clear();
        return users.findByIdWithCommunity(person.getId()).orElseThrow();
    }

    private AppUser person(String name, String role, Community community) {
        AppUser user = TestDataBuilder.appUser(null, name.replace(' ', '.') + "@example.test", role);
        user.setFullName(name);
        user.setCommunity(community);
        user.setPhone(String.valueOf(nextPhone++));
        user.setUserRoles(new HashSet<Role>());
        return em.persist(user);
    }
}
