package com.manacommunity.api.slice.access;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.rbac.SocietyRoles;
import com.manacommunity.api.rbac.history.RoleChange.Kind;
import com.manacommunity.api.rbac.history.RoleChangeRepository;
import com.manacommunity.api.rbac.history.RoleHistoryService;
import com.manacommunity.api.rbac.request.AccessRequest.Status;
import com.manacommunity.api.rbac.request.AccessRequestRepository;
import com.manacommunity.api.rbac.request.AccessRequestResponse;
import com.manacommunity.api.rbac.request.AccessRequestService;
import com.manacommunity.api.rbac.temporary.TemporaryRole;
import com.manacommunity.api.rbac.temporary.TemporaryRoleRepository;
import com.manacommunity.api.rbac.temporary.TemporaryRoleService;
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
import com.manacommunity.api.user.service.RoleAssignmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Asking for a role, and what an administrator's decision does. */
class AccessRequestTest extends BaseRepositoryTest {

    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired AppUserRepository users;
    @Autowired RoleChangeRepository changes;
    @Autowired AccessRequestRepository repository;
    @Autowired TemporaryRoleRepository grants;
    @Autowired TestEntityManager em;

    private final List<ResidentNoticeRequested> notices = new ArrayList<>();
    private RoleHistoryService history;
    private RolePermissionServiceImpl permissions;
    private AccessRequestService requests;
    private TemporaryRoleService temporaryRoles;
    private Community own;
    private Community other;
    private AppUser admin;
    private AppUser member;
    private long nextPhone = 9_200_000_000L;

    @BeforeEach
    void setUp() {
        history = new RoleHistoryService(changes, users);
        permissions = new RolePermissionServiceImpl(roleRepository, rolePermissionRepository, users, mock(AuditService.class), history);
        RoleServiceImpl roles = new RoleServiceImpl();
        ReflectionTestUtils.setField(roles, "roleRepo", roleRepository);
        ReflectionTestUtils.setField(roles, "roleHistory", history);
        SocietyRoles societyRoles = new SocietyRoles(users, permissions, event -> notices.add((ResidentNoticeRequested) event));
        RoleAssignmentService assignment = new RoleAssignmentService(users, roles, permissions, grants);
        temporaryRoles = new TemporaryRoleService(grants, users, rolePermissionRepository, societyRoles, assignment, history);
        requests = new AccessRequestService(repository, users, rolePermissionRepository, assignment, temporaryRoles, societyRoles);
        own = em.persist(Community.builder().name("Own").type("APARTMENT").active(true).build());
        other = em.persist(Community.builder().name("Other").type("APARTMENT").active(true).build());
        admin = person("Asha Rao", "COMMUNITY_ADMIN", own);
        member = person("Ravi Kumar", "MEMBER", own);
        signIn(admin);
        roles.createRole("Gardener", own.getId());
        roles.createRole("Lifeguard", other.getId());
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void onlyTheSocietysOwnOrdinaryRolesAreOffered() {
        assertThat(requests.options(member)).contains("GARDENER")
                .doesNotContain("LIFEGUARD", "MEMBER", "USER", "VENDOR", "ADMIN", "COMMUNITY_ADMIN", "SUPER_ADMIN");
        for (String role : List.of("LIFEGUARD", "COMMUNITY_ADMIN", "super_admin", "ADMIN", "NO_SUCH_ROLE", "GARDENER,ADMIN", "")) {
            assertThatThrownBy(() -> requests.ask(member, role, "Please", null)).as(role).isInstanceOf(InvalidInputException.class);
        }
        assertThat(repository.count()).isZero();
    }

    @Test
    void askingTellsTheAdministratorsAndCannotBeRepeated() {
        AccessRequestResponse asked = requests.ask(member, "gardener", "  I look after the lawn  ", null);
        assertThat(asked.status()).isEqualTo(Status.PENDING);
        assertThat(asked.reason()).isEqualTo("I look after the lawn");
        assertThat(notices).singleElement().satisfies(notice -> {
            assertThat(notice.userId()).isEqualTo(admin.getId());
            assertThat(notice.body()).isEqualTo("Ravi Kumar is asking for the role Gardener.");
        });
        assertThatThrownBy(() -> requests.ask(member, "GARDENER", "Again", null)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> requests.ask(person("New", "MEMBER", own), "GARDENER", " ", null)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> requests.ask(person("Long", "MEMBER", own), "GARDENER", "x".repeat(501), null))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void approvingAddsTheRoleKeepsTheOthersAndIsInTheHistory() {
        Long id = requests.ask(member, "GARDENER", "Lawn", null).id();
        notices.clear();
        AccessRequestResponse done = requests.approve(admin, id, "Welcome", null, false);

        em.flush();
        em.clear();
        assertThat(repository.findById(id).orElseThrow().getStatus()).as("what is stored").isEqualTo(Status.APPROVED);
        assertThat(done.status()).isEqualTo(Status.APPROVED);
        assertThat(done.decidedBy()).isEqualTo("Asha Rao");
        assertThat(roleNamesOf(member)).containsExactlyInAnyOrder("GARDENER", "MEMBER", "USER");
        assertThat(history.list(own.getId(), null, null, 0, 25).content()).filteredOn(change -> change.kind() == Kind.PERSON_ROLES_CHANGED).singleElement()
                .satisfies(change -> assertThat(change.added()).containsExactly("GARDENER"));
        assertThat(notices).singleElement().satisfies(notice -> {
            assertThat(notice.userId()).isEqualTo(member.getId());
            assertThat(notice.body()).isEqualTo("You now have the role Gardener. Welcome");
        });
        assertThat(requests.options(member)).doesNotContain("GARDENER");
        assertThatThrownBy(() -> requests.ask(member, "GARDENER", "Again", null)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> requests.decline(admin, id, null)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void decliningChangesNoRoleAndThePersonMayAskAgain() {
        Long id = requests.ask(member, "GARDENER", "Lawn", null).id();
        requests.decline(admin, id, "Not this season");
        assertThat(roleNamesOf(member)).doesNotContain("GARDENER");
        assertThat(requests.mine(member)).singleElement().satisfies(mine -> {
            assertThat(mine.status()).isEqualTo(Status.DECLINED);
            assertThat(mine.decisionNote()).isEqualTo("Not this season");
            assertThat(mine.decidedBy()).isEqualTo("Asha Rao");
        });
        assertThat(requests.ask(member, "GARDENER", "Summer now", null).status()).isEqualTo(Status.PENDING);
    }

    @Test
    void theApproverIsWarnedThatOwnPermissionsWillBeReplaced() {
        permissions.updateUserPermissions(member.getId(), "MEMBER", List.of("View Gate"), own.getId());
        Long id = requests.ask(member, "GARDENER", "Lawn", null).id();
        assertThat(requests.inSociety(admin, true, 0, 25).content()).singleElement()
                .satisfies(open -> {
                    assertThat(open.replacesOwnPermissions()).isTrue();
                    assertThat(open.currentRoles()).containsExactly("MEMBER");
                });
        requests.approve(admin, id, null, null, false);
        assertThat(rolePermissionRepository.findByUserId(member.getId())).isEmpty();
    }

    @Test
    void nobodyDecidesTheirOwnRequest() {
        Long id = requests.ask(admin, "GARDENER", "For me", null).id();
        assertThatThrownBy(() -> requests.approve(admin, id, null, null, false)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> requests.decline(admin, id, null)).isInstanceOf(InvalidInputException.class);
        assertThat(notices).as("nobody is told about their own request").isEmpty();
        assertThat(requests.approve(person("Second", "COMMUNITY_ADMIN", own), id, null, null, false).status()).isEqualTo(Status.APPROVED);
        assertThat(roleNamesOf(admin)).contains("COMMUNITY_ADMIN", "GARDENER");
    }

    @Test
    void anotherSocietySeesAndDecidesNothing() {
        Long id = requests.ask(member, "GARDENER", "Lawn", null).id();
        AppUser stranger = person("Stranger", "COMMUNITY_ADMIN", other);
        signIn(stranger);
        assertThat(requests.inSociety(stranger, false, 0, 25).content()).isEmpty();
        assertThatThrownBy(() -> requests.approve(stranger, id, null, null, false)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> requests.decline(stranger, id, null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> requests.withdraw(stranger, id)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aRequestForSomeoneWhoLeftOrARoleThatIsGoneCanOnlyBeDeclined() {
        Long moved = requests.ask(member, "GARDENER", "Lawn", null).id();
        member.setCommunity(other);
        em.persistAndFlush(member);
        assertThatThrownBy(() -> requests.approve(admin, moved, null, null, false)).isInstanceOf(InvalidInputException.class);
        assertThat(requests.decline(admin, moved, null).status()).isEqualTo(Status.DECLINED);

        AppUser second = person("Second", "MEMBER", own);
        Long gone = requests.ask(second, "GARDENER", "Lawn", null).id();
        permissions.deleteRole("GARDENER", own.getId());
        em.flush();
        assertThatThrownBy(() -> requests.approve(admin, gone, null, null, false)).isInstanceOf(InvalidInputException.class);
        assertThat(roleRepository.findByNameIgnoreCaseAndCommunityId("GARDENER", own.getId())).isEmpty();
    }

    @Test
    void onlyThePersonWithdrawsAndOnlyWhileItIsOpen() {
        Long id = requests.ask(member, "GARDENER", "Lawn", null).id();
        assertThatThrownBy(() -> requests.withdraw(admin, id)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(requests.withdraw(member, id).status()).isEqualTo(Status.WITHDRAWN);
        assertThatThrownBy(() -> requests.withdraw(member, id)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> requests.approve(admin, id, null, null, false)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void openRequestsComeFirstOldestFirst() {
        Long declined = requests.ask(member, "GARDENER", "One", null).id();
        requests.decline(admin, declined, null);
        Long first = requests.ask(member, "GARDENER", "Two", null).id();
        Long second = requests.ask(person("Second", "MEMBER", own), "GARDENER", "Three", null).id();
        em.flush();
        assertThat(requests.inSociety(admin, false, 0, 25).content()).extracting(AccessRequestResponse::id)
                .containsExactly(first, second, declined);
        assertThat(requests.inSociety(admin, true, 0, 25).content()).extracting(AccessRequestResponse::id)
                .containsExactly(first, second);
    }

    @Test
    void aRoleAskedForUntilADateIsGivenUntilThenAndLeavesTheAccountAlone() {
        permissions.updateUserPermissions(member.getId(), "MEMBER", List.of("View Gate"), own.getId());
        LocalDate day = LocalDate.now().plusDays(10);
        Long id = requests.ask(member, "GARDENER", "Cover", day).id();
        assertThat(notices).singleElement().satisfies(n -> assertThat(n.body())
                .isEqualTo("Ravi Kumar is asking for the role Gardener until " + SocietyRoles.words(day) + "."));
        notices.clear();
        assertThat(requests.approve(admin, id, null, null, false).until()).isEqualTo(day);
        em.flush();
        em.clear();
        AppUser now = users.findById(member.getId()).orElseThrow();
        assertThat(now.hasRole("GARDENER")).isTrue();
        assertThat(roleNamesOf(member)).doesNotContain("GARDENER");
        assertThat(rolePermissionRepository.findByUserId(member.getId())).hasSize(1);
        assertThat(notices).as("told once").singleElement().satisfies(n -> assertThat(n.body())
                .isEqualTo("You now have the role Gardener until " + SocietyRoles.words(day) + "."));
        assertThat(requests.options(now)).as("may still ask to keep it").contains("GARDENER");
    }

    @Test
    void theApproverMayChooseAnotherEndOrNone() {
        LocalDate day = LocalDate.now().plusDays(10);
        Long shorter = requests.ask(member, "GARDENER", "Cover", day).id();
        requests.approve(admin, shorter, null, day.minusDays(5), false);
        assertThat(grants.findAll()).singleElement().satisfies(grant -> assertThat(grant.lastDay()).isEqualTo(day.minusDays(5)));

        Long longer = requests.ask(member, "GARDENER", "Longer", day.plusDays(5)).id();
        requests.approve(admin, longer, null, null, false);
        assertThat(grants.findAll()).as("the one they have is extended").singleElement()
                .satisfies(grant -> assertThat(grant.lastDay()).isEqualTo(day.plusDays(5)));

        Long forGood = requests.ask(member, "GARDENER", "Keep", day).id();
        assertThat(requests.approve(admin, forGood, null, null, true).until()).isNull();
        em.flush();
        em.clear();
        assertThat(roleNamesOf(member)).contains("GARDENER");
        assertThat(grants.findAll()).singleElement().extracting(TemporaryRole::getClosedAt).isNotNull();

        AppUser late = person("Late", "MEMBER", own);
        assertThatThrownBy(() -> requests.ask(late, "GARDENER", "Too late", LocalDate.now().minusDays(1))).isInstanceOf(InvalidInputException.class);
    }

    private List<String> roleNamesOf(AppUser person) {
        return List.of(users.findById(person.getId()).orElseThrow().accountRole().split(", "));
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
