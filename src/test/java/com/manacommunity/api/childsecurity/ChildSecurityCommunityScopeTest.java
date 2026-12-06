package com.manacommunity.api.childsecurity;

import com.manacommunity.api.childsecurity.controller.ChildSecurityController;
import com.manacommunity.api.childsecurity.entity.*;
import com.manacommunity.api.childsecurity.entity.BusBoardingLog.BoardingStatus;
import com.manacommunity.api.childsecurity.entity.BusBoardingLog.BoardingType;
import com.manacommunity.api.childsecurity.entity.BusGateEvent.GateEventType;
import com.manacommunity.api.childsecurity.entity.ChildExitRequest.EscalationState;
import com.manacommunity.api.childsecurity.entity.ChildExitRequest.ExitRequestStatus;
import com.manacommunity.api.childsecurity.entity.ChildExitRequest.ExitType;
import com.manacommunity.api.childsecurity.entity.EscalationLog.EscalationMethod;
import com.manacommunity.api.childsecurity.entity.EscalationLog.EscalationOutcome;
import com.manacommunity.api.childsecurity.entity.GuardianAuthorization.AuthorizationLevel;
import com.manacommunity.api.childsecurity.entity.GuardianAuthorization.GuardianRole;
import com.manacommunity.api.childsecurity.entity.SchoolBusRoute.BusStatus;
import com.manacommunity.api.childsecurity.repository.*;
import com.manacommunity.api.childsecurity.service.BusNotificationPipeline;
import com.manacommunity.api.childsecurity.service.ExitEscalationStateMachine;
import com.manacommunity.api.config.DemoEndpointGuard;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Child-security endpoints serve and change only the caller's own community. Runs the controller
 * and services against real repositories, with two communities' records side by side.
 */
@DisplayName("Child security community scoping")
class ChildSecurityCommunityScopeTest extends BaseRepositoryTest {

    private static final long OURS = 101L;
    private static final long THEIRS = 202L;
    private static final String SHARED_PHONE = "9000000001";

    @Autowired ChildProfileRepository childRepo;
    @Autowired GuardianAuthorizationRepository guardianRepo;
    @Autowired ChildExitRequestRepository exitRepo;
    @Autowired EscalationLogRepository escalationRepo;
    @Autowired SchoolBusRouteRepository routeRepo;
    @Autowired BusBoardingLogRepository boardingRepo;
    @Autowired BusGateEventRepository gateEventRepo;

    private ChildSecurityController controller;
    private Fixture ours;
    private Fixture theirs;

    private record Fixture(SchoolBusRoute route, ChildProfile child, GuardianAuthorization guardian,
                           ChildExitRequest request, EscalationLog escalation, BusBoardingLog boarding,
                           BusGateEvent gateEvent) {}

    @BeforeEach
    void setUp() {
        ExitEscalationStateMachine stateMachine = new ExitEscalationStateMachine(
                exitRepo, escalationRepo, guardianRepo, childRepo, mock(ApplicationEventPublisher.class));
        BusNotificationPipeline pipeline = new BusNotificationPipeline(
                routeRepo, childRepo, boardingRepo, gateEventRepo, guardianRepo);
        controller = new ChildSecurityController(stateMachine, pipeline, childRepo, guardianRepo, exitRepo,
                escalationRepo, routeRepo, boardingRepo, gateEventRepo, mock(DemoEndpointGuard.class),
                new LoggedInUserService(mock(AppUserRepository.class)));
        ours = seed(OURS, "RFID-OURS");
        theirs = seed(THEIRS, "RFID-THEIRS");
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    // ── Reading ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("children and bus routes of another community are not listed")
    void listsOnlyOwnChildrenAndRoutes() {
        UserPrincipal guard = user(OURS, "GUARD");

        assertThat(rows(controller.getAllChildren(guard).getBody()))
                .extracting("id").containsExactly(ours.child().getId());
        assertThat(rows(controller.getAllRoutes(guard).getBody()))
                .extracting("id").containsExactly(ours.route().getId());
    }

    @Test
    @DisplayName("the exit dashboard counts and returns only the caller's community")
    void exitDashboardIsScoped() {
        var dashboard = (ExitEscalationStateMachine.ExitSecurityDashboard)
                controller.getExitDashboard(user(OURS, "ADMIN")).getBody();

        assertThat(dashboard.totalChildren()).isEqualTo(1);
        assertThat(dashboard.exitLockedChildren()).isEqualTo(1);
        assertThat(dashboard.pendingRequests()).isEqualTo(1);
        assertThat(dashboard.children()).extracting(ChildProfile::getId).containsExactly(ours.child().getId());
        assertThat(dashboard.exitRequests()).extracting(ChildExitRequest::getId)
                .containsExactly(ours.request().getId());
        assertThat(dashboard.guardians()).extracting(GuardianAuthorization::getId)
                .containsExactly(ours.guardian().getId());
        assertThat(dashboard.escalationLogs()).extracting(EscalationLog::getId)
                .containsExactly(ours.escalation().getId());
        assertThat(dashboard.escalationsByMethod()).containsOnlyKeys("PUSH_NOTIFICATION")
                .containsValue(1L);
    }

    @Test
    @DisplayName("the bus dashboard counts and returns only the caller's community")
    void busDashboardIsScoped() {
        var dashboard = (BusNotificationPipeline.BusDashboard)
                controller.getBusDashboard(user(OURS, "SECURITY")).getBody();

        assertThat(dashboard.totalRoutes()).isEqualTo(1);
        assertThat(dashboard.busChildren()).isEqualTo(1);
        assertThat(dashboard.todayBoardings()).isEqualTo(1);
        assertThat(dashboard.routes()).extracting(SchoolBusRoute::getId).containsExactly(ours.route().getId());
        assertThat(dashboard.boardings()).extracting(BusBoardingLog::getId)
                .containsExactly(ours.boarding().getId());
        assertThat(dashboard.gateEvents()).extracting(BusGateEvent::getId)
                .containsExactly(ours.gateEvent().getId());
    }

    @Test
    @DisplayName("a community with no records sees empty dashboards")
    void emptyCommunitySeesNothing() {
        UserPrincipal admin = user(303L, "ADMIN");

        var exits = (ExitEscalationStateMachine.ExitSecurityDashboard) controller.getExitDashboard(admin).getBody();
        var buses = (BusNotificationPipeline.BusDashboard) controller.getBusDashboard(admin).getBody();

        assertThat(exits.children()).isEmpty();
        assertThat(exits.guardians()).isEmpty();
        assertThat(exits.escalationLogs()).isEmpty();
        assertThat(buses.routes()).isEmpty();
        assertThat(rows(controller.getAllChildren(admin).getBody())).isEmpty();
    }

    // ── Changing ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("an exit cannot be requested for another community's child")
    void cannotRequestExitForForeignChild() {
        assertThatThrownBy(() -> controller.initiateExit(theirs.child().getId(), "Guard", "G1",
                ExitType.WITH_GUARDIAN.name(), null, null, null, user(OURS, "GUARD")))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(exitRepo.count()).isEqualTo(2);
        assertThat(escalationRepo.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("an admin cannot answer another community's exit request")
    void adminCannotAnswerForeignRequest() {
        assertThatThrownBy(() -> controller.guardianRespond(theirs.request().getId(),
                theirs.guardian().getId(), true, user(OURS, "ADMIN")))
                .isInstanceOf(ResourceNotFoundException.class);

        assertUntouched(theirs);
    }

    @Test
    @DisplayName("matching a guardian's phone does not open another community's exit request")
    void matchingPhoneDoesNotCrossCommunities() {
        assertThatThrownBy(() -> controller.guardianRespond(theirs.request().getId(),
                theirs.guardian().getId(), true, user(OURS, "RESIDENT")))
                .isInstanceOf(UnauthorizedActionException.class)
                .hasMessageContaining("Unknown guardian");
        assertThatThrownBy(() -> controller.guardianRespond(theirs.request().getId(),
                ours.guardian().getId(), true, user(OURS, "RESIDENT")))
                .isInstanceOf(ResourceNotFoundException.class);

        assertUntouched(theirs);
    }

    @Test
    @DisplayName("another community's guardian cannot answer an own request")
    void foreignGuardianCannotAnswerOwnRequest() {
        assertThatThrownBy(() -> controller.guardianRespond(ours.request().getId(),
                theirs.guardian().getId(), true, user(OURS, "ADMIN")))
                .isInstanceOf(UnauthorizedActionException.class);

        assertUntouched(ours);
    }

    @Test
    @DisplayName("a deactivated guardian cannot answer, in person or through an admin")
    void deactivatedGuardianCannotAnswer() {
        ours.guardian().setActive(false);
        guardianRepo.saveAndFlush(ours.guardian());

        for (String role : List.of("RESIDENT", "ADMIN")) {
            for (boolean approved : new boolean[] {true, false}) {
                assertThatThrownBy(() -> controller.guardianRespond(ours.request().getId(),
                        ours.guardian().getId(), approved, user(OURS, role)))
                        .isInstanceOf(UnauthorizedActionException.class)
                        .hasMessageContaining("no longer active");
            }
        }

        assertUntouched(ours);
    }

    @Test
    @DisplayName("a timeout with every guardian deactivated locks the request and takes it off the sweep")
    void timeoutWithoutActiveGuardianLocksRequest() {
        ours.guardian().setActive(false);
        guardianRepo.saveAndFlush(ours.guardian());

        controller.processTimeout(ours.request().getId(), user(OURS, "GUARD"));

        assertThat(exitRepo.findById(ours.request().getId()).orElseThrow().getStatus())
                .isEqualTo(ExitRequestStatus.AUTO_LOCKED);
        assertThat(exitRepo.findPendingRequests()).extracting(ChildExitRequest::getId)
                .containsExactly(theirs.request().getId());
        assertThat(escalationRepo.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("a timeout cannot be forced on another community's exit request")
    void cannotTimeOutForeignRequest() {
        assertThatThrownBy(() -> controller.processTimeout(theirs.request().getId(), user(OURS, "GUARD")))
                .isInstanceOf(ResourceNotFoundException.class);

        assertUntouched(theirs);
        assertThat(escalationRepo.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("another community's bus tag cannot be scanned")
    void cannotScanForeignBus() {
        assertThatThrownBy(() -> controller.rfidScan("RFID-THEIRS", "G1", "Guard", user(OURS, "GUARD")))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(routeRepo.findById(theirs.route().getId()).orElseThrow().getCurrentStatus())
                .isEqualTo(BusStatus.EN_ROUTE_DROP);
        assertThat(boardingRepo.count()).isEqualTo(2);
        assertThat(gateEventRepo.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("another community's drop-off cannot be confirmed")
    void cannotConfirmForeignDropoff() {
        assertThatThrownBy(() -> controller.confirmDropoff(theirs.boarding().getId(), "Guard",
                user(OURS, "GUARD")))
                .isInstanceOf(ResourceNotFoundException.class);

        BusBoardingLog boarding = boardingRepo.findById(theirs.boarding().getId()).orElseThrow();
        assertThat(boarding.getBoardingStatus()).isEqualTo(BoardingStatus.BOARDED);
        assertThat(boarding.getDroppedConfirmedBy()).isNull();
    }

    @Test
    @DisplayName("a bus scan ignores another community's child that points at the route")
    void scanSkipsForeignChildOnOwnRoute() {
        theirs.child().setBusRouteId(ours.route().getId());
        childRepo.saveAndFlush(theirs.child());

        var result = (BusNotificationPipeline.BusArrivalResult)
                controller.rfidScan("RFID-OURS", "G1", "Guard", user(OURS, "GUARD")).getBody();

        assertThat(result.childrenOnRoute()).isEqualTo(1);
        assertThat(result.boardingLogs()).extracting(BusBoardingLog::getChildId)
                .containsExactly(ours.child().getId());
        assertThat(result.notifications()).extracting(BusNotificationPipeline.ParentNotification::childId)
                .containsExactly(ours.child().getId());
    }

    @Test
    @DisplayName("two communities may use the same tag value without seeing each other's bus")
    void sharedTagResolvesToOwnBus() {
        theirs.route().setRfidTagId("RFID-OURS");
        routeRepo.saveAndFlush(theirs.route());

        var result = (BusNotificationPipeline.BusArrivalResult)
                controller.rfidScan("RFID-OURS", "G1", "Guard", user(OURS, "GUARD")).getBody();

        assertThat(result.bus().getId()).isEqualTo(ours.route().getId());
    }

    @Test
    @DisplayName("the caller's own community can still run the whole flow")
    void ownCommunityCanStillAct() {
        UserPrincipal guard = user(OURS, "GUARD");

        controller.processTimeout(ours.request().getId(), guard);
        assertThat(exitRepo.findById(ours.request().getId()).orElseThrow().getEscalationState())
                .isEqualTo(EscalationState.IVR_TRIGGERED);

        controller.guardianRespond(ours.request().getId(), ours.guardian().getId(), true, user(OURS, "RESIDENT"));
        assertThat(exitRepo.findById(ours.request().getId()).orElseThrow().getStatus())
                .isEqualTo(ExitRequestStatus.APPROVED);

        controller.confirmDropoff(ours.boarding().getId(), "Guard", guard);
        assertThat(boardingRepo.findById(ours.boarding().getId()).orElseThrow().getBoardingStatus())
                .isEqualTo(BoardingStatus.DROPPED_SAFE);

        var created = (ChildExitRequest) controller.initiateExit(ours.child().getId(), "Guard", "G1",
                ExitType.WITH_GUARDIAN.name(), null, null, null, guard).getBody();
        assertThat(created.getCommunityId()).isEqualTo(String.valueOf(OURS));
    }

    // ── Which community the caller is in ─────────────────────────────────

    @Test
    @DisplayName("selecting another community does not widen a society admin's access")
    void selectedTenantIsIgnoredForNonSuperAdmin() {
        TenantContext.setTenant(null, THEIRS);

        assertThat(rows(controller.getAllChildren(user(OURS, "ADMIN")).getBody()))
                .extracting("id").containsExactly(ours.child().getId());
    }

    @Test
    @DisplayName("a super admin sees the one community selected for the request")
    void superAdminFollowsSelectedTenant() {
        TenantContext.setTenant(null, THEIRS);

        assertThat(rows(controller.getAllChildren(user(OURS, "SUPER_ADMIN")).getBody()))
                .extracting("id").containsExactly(theirs.child().getId());
    }

    @Test
    @DisplayName("a caller without a community is refused")
    void callerWithoutCommunityIsRefused() {
        AppUser caller = AppUser.builder().id(1L).role("ADMIN").build();
        UserPrincipal principal = new UserPrincipal(1L, "a@example.test", "x", List.of(), caller);

        assertThatThrownBy(() -> controller.getAllChildren(principal)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.getBusDashboard(principal)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("demo data is written to the caller's community only")
    void demoDataBelongsToCaller() {
        controller.seedDemoData(user(303L, "SUPER_ADMIN"));

        assertThat(childRepo.findByCommunityId("303")).hasSize(5);
        assertThat(rows(controller.getAllChildren(user(303L, "ADMIN")).getBody())).hasSize(5);
        assertThat(rows(controller.getAllChildren(user(OURS, "ADMIN")).getBody())).hasSize(1);
        assertThat(childRepo.findAll()).extracting(ChildProfile::getCommunityId)
                .containsOnly("101", "202", "303");
    }

    // ── Fixtures ─────────────────────────────────────────────────────────

    private static List<?> rows(Object body) {
        return (List<?>) body;
    }

    private static UserPrincipal user(long communityId, String role) {
        AppUser user = AppUser.builder().id(communityId).role(role).phone(SHARED_PHONE)
                .community(Community.builder().id(communityId).build())
                .build();
        return new UserPrincipal(communityId, "user" + communityId + "@example.test", "x", List.of(), user);
    }

    private void assertUntouched(Fixture fixture) {
        ChildExitRequest request = exitRepo.findById(fixture.request().getId()).orElseThrow();
        assertThat(request.getStatus()).isEqualTo(ExitRequestStatus.PENDING);
        assertThat(request.getEscalationState()).isEqualTo(EscalationState.AWAITING_PRIMARY);
        assertThat(escalationRepo.findById(fixture.escalation().getId()).orElseThrow().getOutcome())
                .isEqualTo(EscalationOutcome.PENDING);
    }

    private Fixture seed(long community, String tag) {
        String communityId = String.valueOf(community);
        SchoolBusRoute route = routeRepo.save(SchoolBusRoute.builder()
                .communityId(communityId).routeCode("RT-" + community).schoolName("School " + community)
                .busNumber("BUS-" + community).rfidTagId(tag).isActive(true)
                .currentStatus(BusStatus.EN_ROUTE_DROP).build());
        ChildProfile child = childRepo.save(ChildProfile.builder()
                .communityId(communityId).childName("Child " + community).schoolName("School " + community)
                .busRouteId(route.getId()).exitLockEnabled(true)
                .status(ChildProfile.ChildStatus.ACTIVE).build());
        GuardianAuthorization guardian = guardianRepo.save(GuardianAuthorization.builder()
                .childId(child.getId()).communityId(communityId).guardianName("Parent " + community)
                .guardianPhone(SHARED_PHONE).role(GuardianRole.PRIMARY_PARENT)
                .authLevel(AuthorizationLevel.FULL_APPROVE).escalationOrder(1)
                .ivrEnabled(true).pushNotificationEnabled(true).isActive(true).build());
        ChildExitRequest request = exitRepo.save(ChildExitRequest.builder()
                .childId(child.getId()).childName(child.getChildName()).communityId(communityId)
                .exitType(ExitType.WITH_GUARDIAN).status(ExitRequestStatus.PENDING)
                .escalationState(EscalationState.AWAITING_PRIMARY).requestedAt(LocalDateTime.now())
                .escalationTimeoutSeconds(60).totalEscalationAttempts(1).build());
        EscalationLog escalation = escalationRepo.save(EscalationLog.builder()
                .exitRequestId(request.getId()).guardianId(guardian.getId())
                .method(EscalationMethod.PUSH_NOTIFICATION).outcome(EscalationOutcome.PENDING)
                .initiatedAt(LocalDateTime.now()).attemptNumber(1).build());
        BusBoardingLog boarding = boardingRepo.save(BusBoardingLog.builder()
                .busRouteId(route.getId()).childId(child.getId()).communityId(communityId)
                .boardingDate(LocalDate.now()).boardingType(BoardingType.AFTERNOON_DROP)
                .boardingStatus(BoardingStatus.BOARDED).boardedAt(LocalDateTime.now()).build());
        BusGateEvent gateEvent = gateEventRepo.saveAndFlush(BusGateEvent.builder()
                .busRouteId(route.getId()).communityId(communityId).rfidTagId(tag)
                .eventType(GateEventType.RFID_ENTRY).scannedAt(LocalDateTime.now()).build());
        return new Fixture(route, child, guardian, request, escalation, boarding, gateEvent);
    }
}
