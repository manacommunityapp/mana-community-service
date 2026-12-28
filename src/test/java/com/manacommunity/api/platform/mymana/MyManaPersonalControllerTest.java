package com.manacommunity.api.platform.mymana;

import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.events.entity.EventActivityRegistration;
import com.manacommunity.api.events.entity.EventProgram;
import com.manacommunity.api.events.repository.EventActivityRegistrationRepository;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderRouterService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.InvitationResponse;
import com.manacommunity.api.socialhub.entity.SocialCircle;
import com.manacommunity.api.socialhub.entity.SocialCircleMember;
import com.manacommunity.api.socialhub.repository.SocialCircleMemberRepository;
import com.manacommunity.api.socialhub.repository.SocialCircleRepository;
import com.manacommunity.api.socialhub.service.SocialHubCircleService;
import com.manacommunity.api.sportsops.entity.OpenPlayParticipant;
import com.manacommunity.api.sportsops.entity.OpenPlaySession;
import com.manacommunity.api.sportsops.repository.OpenPlayParticipantRepository;
import com.manacommunity.api.sportsops.repository.OpenPlaySessionRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("MyManaPersonalController standalone account tests")
class MyManaPersonalControllerTest {

    @Mock private LoggedInUserService loggedInUserService;
    @Mock private SocialCircleMemberRepository circleMemberRepository;
    @Mock private SocialCircleRepository circleRepository;
    @Mock private SocialHubCircleService socialHubCircleService;
    @Mock private FreshOrderRouterService freshOrderRouterService;
    @Mock private OpenPlayParticipantRepository openPlayParticipantRepository;
    @Mock private OpenPlaySessionRepository openPlaySessionRepository;
    @Mock private UserAddressRepository userAddressRepository;
    @Mock private EventActivityRegistrationRepository eventActivityRegistrationRepository;
    @Mock private ResourceBookingRepository resourceBookingRepository;

    private MyManaPersonalController controller;

    @BeforeEach
    void setUp() {
        controller = new MyManaPersonalController(
                loggedInUserService,
                circleMemberRepository,
                circleRepository,
                socialHubCircleService,
                freshOrderRouterService,
                openPlayParticipantRepository,
                openPlaySessionRepository,
                userAddressRepository,
                eventActivityRegistrationRepository,
                resourceBookingRepository
        );
    }

    @Test
    @DisplayName("Standalone user without a community receives profile, external circle memberships, and activity")
    void standaloneUser_getsProfileMembershipsAndActivity() {
        AppUser standalone = new AppUser();
        standalone.setId(99L);
        standalone.setFullName("Open User");
        standalone.setEmail("open@mana.test");
        standalone.setPhone("9876543210");
        standalone.setRole("MEMBER");
        standalone.setIsActive(true);
        standalone.setCommunity(null);

        UserPrincipal principal = new UserPrincipal(99L, "open@mana.test", "", List.of(), standalone);
        when(loggedInUserService.resolve(principal)).thenReturn(standalone);

        SocialCircleMember membership = SocialCircleMember.builder()
                .circleId(100L).communityId(10L).roleCode("MEMBER").status("ACTIVE").isExternal(true).build();
        SocialCircle circle = SocialCircle.builder().id(100L).name("Miyapur Badminton Circle").build();
        when(circleMemberRepository.findByUser_IdAndStatus(99L, "ACTIVE")).thenReturn(List.of(membership));
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));

        InvitationResponse invite = InvitationResponse.builder().id(7L).circleId(200L).circleName("Rose Kitty").status("PENDING").build();
        when(socialHubCircleService.listMyInvitations(standalone)).thenReturn(List.of(invite));
        when(freshOrderRouterService.getMyFreshOrders(99L)).thenReturn(List.of(Map.of("orderId", 501L, "status", "DELIVERED")));
        OpenPlayParticipant openPlayParticipant = new OpenPlayParticipant();
        openPlayParticipant.setSessionId(401L);
        openPlayParticipant.setUserId(99L);
        openPlayParticipant.setConfirmed(true);
        OpenPlaySession openPlaySession = new OpenPlaySession();
        openPlaySession.setId(401L);
        openPlaySession.setSport("Badminton");
        openPlaySession.setStatus("OPEN");
        when(openPlayParticipantRepository.findByUserIdOrderByJoinedAtDesc(99L)).thenReturn(List.of(openPlayParticipant));
        when(openPlaySessionRepository.findById(401L)).thenReturn(Optional.of(openPlaySession));
        when(userAddressRepository.countByUserId(99L)).thenReturn(2L);

        EventProgram program = new EventProgram();
        program.setId(701L);
        program.setTitle("Community Yoga");
        EventActivityRegistration eventReg = new EventActivityRegistration();
        eventReg.setId(702L);
        eventReg.setProgram(program);
        eventReg.setCommunityId(10L);
        eventReg.setHeadCount(2);
        when(eventActivityRegistrationRepository.findByUserIdOrderByRegisteredAtDesc(99L)).thenReturn(List.of(eventReg));

        Resource resource = new Resource();
        resource.setId(801L);
        resource.setName("Badminton Court 1");
        ResourceBooking booking = new ResourceBooking();
        booking.setId(802L);
        booking.setBookingNumber("BK-802");
        booking.setResource(resource);
        booking.setStatus(BookingStatus.CONFIRMED);
        when(resourceBookingRepository.findByBookedByIdOrderByBookingDateDescStartTimeDesc(99L)).thenReturn(List.of(booking));

        Map<String, Object> profile = controller.getMyProfile(principal).getBody();
        assertNotNull(profile);
        assertEquals(false, profile.get("hasResidentialCommunity"));
        assertNull(profile.get("communityId"));

        Map<String, Object> memberships = controller.getMyMemberships(principal).getBody();
        assertNotNull(memberships);
        assertEquals(false, memberships.get("hasResidentialCommunity"));
        List<?> circles = (List<?>) memberships.get("socialCircles");
        assertEquals(1, circles.size());

        Map<String, Object> activity = controller.getMyActivity(principal).getBody();
        assertNotNull(activity);
        @SuppressWarnings("unchecked")
        Map<String, Object> counts = (Map<String, Object>) activity.get("counts");
        assertEquals(1, counts.get("pendingInvitations"));
        assertEquals(1, counts.get("activeCircles"));
        assertEquals(1, counts.get("freshOrders"));
        assertEquals(1, counts.get("openPlaySessions"));
        assertEquals(1, counts.get("eventRegistrations"));
        assertEquals(1, counts.get("facilityBookings"));
        assertEquals(2L, counts.get("savedAddresses"));
        List<?> playRows = (List<?>) activity.get("openPlaySessions");
        assertEquals(1, playRows.size());
        assertEquals(1, ((List<?>) activity.get("eventRegistrations")).size());
        assertEquals(1, ((List<?>) activity.get("facilityBookings")).size());
    }

    @Test
    @DisplayName("Resident user receives linked residential community in memberships")
    void residentUser_includesResidentialCommunity() {
        Community society = new Community();
        society.setId(10L);
        society.setName("Emerald Greens");

        AppUser resident = new AppUser();
        resident.setId(10L);
        resident.setFullName("Resident User");
        resident.setRole("RESIDENT");
        resident.setIsActive(true);
        resident.setCommunity(society);

        UserPrincipal principal = new UserPrincipal(10L, "res@mana.test", "", List.of(), resident);
        when(loggedInUserService.resolve(principal)).thenReturn(resident);
        when(circleMemberRepository.findByUser_IdAndStatus(10L, "ACTIVE")).thenReturn(List.of());

        Map<String, Object> memberships = controller.getMyMemberships(principal).getBody();
        assertNotNull(memberships);
        assertEquals(true, memberships.get("hasResidentialCommunity"));
        assertEquals(1, ((List<?>) memberships.get("residentialCommunities")).size());
    }
}
