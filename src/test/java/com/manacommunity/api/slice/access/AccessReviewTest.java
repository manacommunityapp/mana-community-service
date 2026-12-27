package com.manacommunity.api.slice.access;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.rbac.SocietyRoles;
import com.manacommunity.api.rbac.history.RoleChangeRepository;
import com.manacommunity.api.rbac.history.RoleChangeResponse;
import com.manacommunity.api.rbac.history.RoleHistoryService;
import com.manacommunity.api.rbac.review.AccessReviewItem.Decision;
import com.manacommunity.api.rbac.review.AccessReviewItemRepository;
import com.manacommunity.api.rbac.review.AccessReviewItemResponse;
import com.manacommunity.api.rbac.review.AccessReviewJob;
import com.manacommunity.api.rbac.review.AccessReviewOverview;
import com.manacommunity.api.rbac.review.AccessReviewRepository;
import com.manacommunity.api.rbac.review.AccessReviewScheduleRepository;
import com.manacommunity.api.rbac.review.AccessReviewService;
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
import com.manacommunity.api.user.service.RoleAssignmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Going through who holds which role: what is listed, what a decision does, and that nothing is lost without one. */
class AccessReviewTest extends BaseRepositoryTest {

    private static final String WATER = "Water Lawn";

    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository permissionRows;
    @Autowired AppUserRepository users;
    @Autowired RoleChangeRepository changes;
    @Autowired TemporaryRoleRepository grants;
    @Autowired AccessReviewRepository reviewRows;
    @Autowired AccessReviewItemRepository itemRows;
    @Autowired AccessReviewScheduleRepository schedules;
    @Autowired TestEntityManager em;

    private final List<ResidentNoticeRequested> notices = new ArrayList<>();
    private final LocalDate today = LocalDate.now();
    private RoleHistoryService history;
    private RolePermissionServiceImpl permissions;
    private RoleAssignmentService assignment;
    private TemporaryRoleService temporaryRoles;
    private AccessReviewService reviews;
    private AccessReviewJob job;
    private Community own;
    private Community other;
    private AppUser admin;
    private AppUser second;
    private AppUser gardener;
    private long nextPhone = 9_400_000_000L;

    @BeforeEach
    void setUp() {
        history = new RoleHistoryService(changes, users);
        permissions = new RolePermissionServiceImpl(roleRepository, permissionRows, users, mock(AuditService.class), history);
        RoleServiceImpl roles = new RoleServiceImpl();
        ReflectionTestUtils.setField(roles, "roleRepo", roleRepository);
        ReflectionTestUtils.setField(roles, "roleHistory", history);
        assignment = new RoleAssignmentService(users, roles, permissions, grants);
        SocietyRoles society = new SocietyRoles(users, permissions, event -> notices.add((ResidentNoticeRequested) event));
        temporaryRoles = new TemporaryRoleService(grants, users, permissionRows, society, assignment, history);
        reviews = new AccessReviewService(reviewRows, itemRows, schedules, users, permissionRows, permissions, assignment, society);
        job = new AccessReviewJob(reviewRows, schedules, reviews);
        own = em.persist(Community.builder().name("Own").type("APARTMENT").active(true).build());
        other = em.persist(Community.builder().name("Other").type("APARTMENT").active(true).build());
        admin = person("Asha Rao", "COMMUNITY_ADMIN, USER", own);
        second = person("Bala Sen", "COMMUNITY_ADMIN", own);
        gardener = person("Ravi Kumar", "GARDENER, MEMBER", own);
        roles.createRole("Gardener", own.getId());
        permissions.updateRolePermissions("GARDENER", own.getId(), List.of(WATER));
    }

    @Test
    void itListsRolesBeyondTheEverydayOnesAndIndividualPermissions() {
        for (String role : List.of("MEMBER", "USER", "RESIDENT, USER", "USER,OWNER", "TENANT", "vendor", "MEMBER, OWNER, USER")) {
            person("Everyday " + role.replaceAll("[^A-Za-z]", ""), role, own);
        }
        person("Platform Person", "SUPER_ADMIN", own);
        person("Elsewhere", "GARDENER", other);
        AppUser visitor = person("Visitor", "TREASURER", own);
        visitor.setRoleCommunityId(other.getId());
        AppUser away = person("Zoya Away", "TREASURER", other);
        away.setRoleCommunityId(own.getId());
        AppUser off = person("Omar Off", "TREASURER", own);
        off.setIsActive(false);
        AppUser special = person("Sita Special", "MEMBER", own);
        permissions.updateUserPermissions(special.getId(), "MEMBER", List.of("View Gate", WATER), own.getId());
        AppUser helper = person("Hari Helper", "MEMBER", own);
        temporaryRoles.give(admin, helper.getId(), "GARDENER", null, today.plusDays(9));

        AccessReviewOverview.Summary open = start();
        assertThat(open.startedBy()).isEqualTo("Asha Rao");
        assertThat(open.dueOn()).isEqualTo(today.plusDays(14));
        assertThat(open.open()).isEqualTo(6);
        List<AccessReviewItemResponse> listed = items(open);
        assertThat(listed).extracting(AccessReviewItemResponse::personName)
                .containsExactly("Asha Rao", "Bala Sen", "Omar Off", "Ravi Kumar", "Sita Special", "Zoya Away");
        assertThat(listed).extracting(AccessReviewItemResponse::role)
                .containsExactly("COMMUNITY_ADMIN", "COMMUNITY_ADMIN", "TREASURER", "GARDENER", null, "TREASURER");
        assertThat(listed).extracting(AccessReviewItemResponse::mine).containsExactly(true, false, false, false, false, false);
        assertThat(listed).extracting(AccessReviewItemResponse::accountOff).containsExactly(false, false, true, false, false, false);
        assertThat(listed.get(4).permissions()).containsExactly("View Gate", WATER);
        assertThat(listed).allMatch(AccessReviewItemResponse::held);
    }

    @Test
    void removingARoleTakesOnlyThatOneAway() {
        AccessReviewOverview.Summary open = start();
        notices.clear();
        AccessReviewOverview after = decide(open, "Ravi Kumar", false);
        AppUser now = fresh(gardener);
        assertThat(now.accountRole()).contains("MEMBER").doesNotContain("GARDENER");
        assertThat(after.current().removed()).isEqualTo(1);
        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.userId()).isEqualTo(gardener.getId());
            assertThat(n.body()).isEqualTo("You no longer have the role Gardener.");
        });
        assertThat(history.list(own.getId(), null, gardener.getId(), 0, 9).content().get(0).removed()).containsExactly("GARDENER");
        assertThat(item(open, "Ravi Kumar")).satisfies(i -> {
            assertThat(i.decision()).isEqualTo(Decision.REMOVE);
            assertThat(i.decidedBy()).isEqualTo("Asha Rao");
        });
        assertThatThrownBy(() -> decide(open, "Ravi Kumar", true)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void someoneWithOnlyThatRoleKeepsTheBaseRole() {
        AppUser only = person("Only One", "GARDENER", own);
        decide(start(), "Only One", false);
        assertThat(fresh(only).accountRole()).isEqualTo("USER");
    }

    @Test
    void individualPermissionsCanBeRemovedAndTheRolesStay() {
        permissions.updateUserPermissions(gardener.getId(), "GARDENER", List.of("View Gate"), own.getId());
        AccessReviewOverview.Summary open = start();
        List<AccessReviewItemResponse> his = items(open).stream().filter(i -> i.personName().equals("Ravi Kumar")).toList();
        assertThat(his).extracting(AccessReviewItemResponse::role).containsExactly("GARDENER", null);
        assertThat(his.get(0).replacesOwnPermissions()).isTrue();
        reviews.decide(admin, open.id(), List.of(his.get(1).id()), false);
        AppUser now = fresh(gardener);
        assertThat(now.accountRole()).contains("GARDENER");
        assertThat(permissions.getEffectivePermissionsForUser(now)).contains(WATER).doesNotContain("View Gate");
    }

    @Test
    void removingTheRoleFirstAlsoEndsTheIndividualPermissions() {
        permissions.updateUserPermissions(gardener.getId(), "GARDENER", List.of("View Gate"), own.getId());
        AccessReviewOverview.Summary open = start();
        List<Long> his = items(open).stream().filter(i -> i.personName().equals("Ravi Kumar")).map(AccessReviewItemResponse::id).toList();
        reviews.decide(admin, open.id(), his, false);
        em.flush();
        em.clear();
        assertThat(items(open)).filteredOn(i -> his.contains(i.id())).allMatch(i -> !i.held() && i.decision() != null)
                .extracting(AccessReviewItemResponse::decision).contains(Decision.REMOVE);
        assertThat(permissionRows.findByUserId(gardener.getId())).isEmpty();
    }

    @Test
    void keepingChangesNothingAndCanBeReconsidered() {
        AccessReviewOverview.Summary open = start();
        assertThat(decide(open, "Ravi Kumar", true).current().kept()).isEqualTo(1);
        assertThat(fresh(gardener).accountRole()).isEqualTo("GARDENER, MEMBER");
        assertThat(decide(open, "Ravi Kumar", false).current()).satisfies(c -> {
            assertThat(c.kept()).isZero();
            assertThat(c.removed()).isEqualTo(1);
        });
    }

    @Test
    void nobodyDecidesTheirOwnAccessAndOneRefusalStopsTheWholeChoice() {
        AccessReviewOverview.Summary open = start();
        List<Long> all = items(open).stream().map(AccessReviewItemResponse::id).toList();
        assertThatThrownBy(() -> reviews.decide(admin, open.id(), all, true)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Another administrator");
        assertThatThrownBy(() -> reviews.decide(admin, open.id(), List.of(), true)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> reviews.decide(admin, open.id(), List.of(-1L), true)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theOnlyAdministratorIsNotRemoved() {
        assignment.assign(admin, fresh(second), List.of("MEMBER"));
        AppUser platform = person("Platform Person", "SUPER_ADMIN", own);
        AccessReviewOverview.Summary open = start();
        Long item = item(open, "Asha Rao").id();
        assertThatThrownBy(() -> reviews.decide(platform, open.id(), List.of(item), false))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("only administrator");
        assertThat(fresh(admin).accountRole()).contains("COMMUNITY_ADMIN");
        reviews.decide(platform, open.id(), List.of(item), true);
        assertThat(item(open, "Asha Rao").decidedBy()).isEqualTo("Platform administrator");
    }

    @Test
    void anotherAdministratorCanBeRemovedByACommunityAdministrator() {
        decide(start(), "Bala Sen", false);
        assertThat(fresh(second).accountRole()).isEqualTo("USER");
    }

    @Test
    void someoneUsingAnotherCommunityKeepsTheirRolesForNow() {
        AppUser away = person("Zoya Away", "GARDENER", other);
        away.setRoleCommunityId(own.getId());
        AccessReviewOverview.Summary open = start();
        assertThatThrownBy(() -> decide(open, "Zoya Away", false)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("another community");
        assertThat(decide(open, "Zoya Away", true).current().kept()).isEqualTo(1);
    }

    @Test
    void whatWasLostMeanwhileNeedsNoDecision() {
        AccessReviewOverview.Summary open = start();
        assignment.assign(admin, fresh(gardener), List.of("MEMBER"));
        assertThat(reviews.overview(admin).current().open()).isEqualTo(2);
        assertThat(item(open, "Ravi Kumar").held()).isFalse();
        decide(open, "Ravi Kumar", true);
        assertThat(item(open, "Ravi Kumar").decision()).isEqualTo(Decision.GONE);
    }

    @Test
    void theLastDecisionFinishesIt() {
        AccessReviewOverview.Summary open = start();
        decide(open, "Ravi Kumar", true);
        decide(open, "Bala Sen", true);
        AccessReviewOverview done = reviews.decide(second, open.id(), List.of(item(open, "Asha Rao").id()), true);
        assertThat(done.current()).isNull();
        assertThat(done.past()).singleElement().satisfies(p -> {
            assertThat(p.kept()).isEqualTo(3);
            assertThat(p.open()).isZero();
            assertThat(p.finishedBy()).isEqualTo("Bala Sen");
        });
        assertThatThrownBy(() -> decide(open, "Ravi Kumar", false)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void finishingEarlyLeavesTheRestAsItWas() {
        AccessReviewOverview.Summary open = start();
        notices.clear();
        AccessReviewOverview done = reviews.finish(admin, open.id());
        assertThat(done.current()).isNull();
        assertThat(done.past().get(0).open()).isEqualTo(3);
        assertThat(fresh(gardener).accountRole()).isEqualTo("GARDENER, MEMBER");
        assertThat(notices).singleElement().satisfies(n -> {
            assertThat(n.userId()).isEqualTo(second.getId());
            assertThat(n.body()).isEqualTo("0 kept, 0 removed, 3 not decided and left as they were.");
        });
        assertThat(start().id()).as("and another can start").isNotEqualTo(open.id());
    }

    @Test
    void oneIsOpenAtATimeAndTheLastDayIsNear() {
        assertThatThrownBy(() -> reviews.start(admin, today.minusDays(1))).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> reviews.start(admin, today.plusDays(91))).isInstanceOf(InvalidInputException.class);
        start();
        assertThatThrownBy(this::start).isInstanceOf(InvalidInputException.class).hasMessageContaining("already open");
    }

    @Test
    void anotherSocietySeesAndChangesNothing() {
        AccessReviewOverview.Summary open = start();
        AppUser stranger = person("Stranger", "COMMUNITY_ADMIN", other);
        assertThat(reviews.overview(stranger).current()).isNull();
        Long id = item(open, "Ravi Kumar").id();
        assertThatThrownBy(() -> reviews.items(stranger, open.id())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> reviews.decide(stranger, open.id(), List.of(id), false)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> reviews.finish(stranger, open.id())).isInstanceOf(ResourceNotFoundException.class);
        AccessReviewOverview.Summary theirs = reviews.start(stranger, null).current();
        assertThatThrownBy(() -> reviews.decide(stranger, theirs.id(), List.of(id), false)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(fresh(gardener).accountRole()).contains("GARDENER");
    }

    @Test
    void theyStartByThemselvesOnTheDayAndTakeNothingAway() {
        assertThatThrownBy(() -> reviews.schedule(admin, 1)).isInstanceOf(InvalidInputException.class);
        assertThat(reviews.schedule(admin, 3).nextOn()).isEqualTo(today.plusMonths(3));
        assertThat(reviews.schedule(admin, 6)).satisfies(o -> assertThat(o.everyMonths()).isEqualTo(6));
        job.run();
        assertThat(reviewRows.count()).as("not yet").isZero();

        makeDue();
        job.run();
        job.run();
        AccessReviewOverview now = reviews.overview(admin);
        assertThat(reviewRows.count()).isEqualTo(1);
        assertThat(now.current().startedBy()).isNull();
        assertThat(now.nextOn()).isEqualTo(today.plusMonths(6));
        assertThat(notices).extracting(ResidentNoticeRequested::userId).containsExactlyInAnyOrder(admin.getId(), second.getId());

        makeDue();
        job.run();
        assertThat(reviewRows.count()).as("one still open counts as this one").isEqualTo(1);
        assertThat(fresh(gardener).accountRole()).contains("GARDENER");
        assertThat(reviews.schedule(admin, null).everyMonths()).isNull();
        assertThat(reviews.schedule(admin, null).nextOn()).isNull();
    }

    @Test
    void administratorsAreRemindedOnceBeforeAndOnceAfterTheDay() {
        AccessReviewOverview.Summary open = start();
        notices.clear();
        job.run();
        assertThat(notices).as("too early").isEmpty();
        moveDue(open.id(), today.plusDays(3));
        job.run();
        job.run();
        assertThat(notices).hasSize(2).extracting(ResidentNoticeRequested::body)
                .containsOnly("The access review is due on " + SocietyRoles.words(today.plusDays(3)) + ", with 3 decisions left.");
        notices.clear();
        moveDue(open.id(), today.minusDays(1));
        job.run();
        job.run();
        assertThat(notices).hasSize(2).allMatch(n -> n.body().startsWith("The access review was due on "));
        assertThat(reviews.overview(admin).current()).as("it stays open").isNotNull();
    }

    private AccessReviewOverview.Summary start() {
        em.flush();
        return reviews.start(admin, null).current();
    }

    private AccessReviewOverview decide(AccessReviewOverview.Summary review, String name, boolean keep) {
        return reviews.decide(admin, review.id(), List.of(item(review, name).id()), keep);
    }

    private List<AccessReviewItemResponse> items(AccessReviewOverview.Summary review) {
        return reviews.items(admin, review.id());
    }

    private AccessReviewItemResponse item(AccessReviewOverview.Summary review, String name) {
        return items(review).stream().filter(i -> name.equals(i.personName())).findFirst().orElseThrow();
    }

    private void makeDue() {
        em.flush();
        em.getEntityManager().createQuery("UPDATE AccessReviewSchedule s SET s.nextOn = :day").setParameter("day", today).executeUpdate();
        em.clear();
    }

    private void moveDue(Long id, LocalDate day) {
        em.flush();
        em.getEntityManager().createQuery("UPDATE AccessReview r SET r.dueOn = :day WHERE r.id = :id")
                .setParameter("day", day).setParameter("id", id).executeUpdate();
        em.clear();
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
