package com.manacommunity.api.platform.mymana;

import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.events.entity.EventActivityRegistration;
import com.manacommunity.api.events.repository.EventActivityRegistrationRepository;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderRouterService;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.InvitationResponse;
import com.manacommunity.api.socialhub.entity.SocialCircle;
import com.manacommunity.api.socialhub.entity.SocialCircleMember;
import com.manacommunity.api.socialhub.repository.SocialCircleMemberRepository;
import com.manacommunity.api.socialhub.repository.SocialCircleRepository;
import com.manacommunity.api.socialhub.service.SocialHubCircleService;
import com.manacommunity.api.sportsops.entity.OpenPlayParticipant;
import com.manacommunity.api.sportsops.repository.OpenPlayParticipantRepository;
import com.manacommunity.api.sportsops.repository.OpenPlaySessionRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Personal "My Mana" endpoints usable by standalone accounts (without requiring
 * a residential community membership) as well as verified society residents.
 */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MyManaPersonalController {

    private final LoggedInUserService loggedInUserService;
    private final SocialCircleMemberRepository circleMemberRepository;
    private final SocialCircleRepository circleRepository;
    private final SocialHubCircleService socialHubCircleService;
    private final FreshOrderRouterService freshOrderRouterService;
    private final OpenPlayParticipantRepository openPlayParticipantRepository;
    private final OpenPlaySessionRepository openPlaySessionRepository;
    private final UserAddressRepository userAddressRepository;
    private final EventActivityRegistrationRepository eventActivityRegistrationRepository;
    private final ResourceBookingRepository resourceBookingRepository;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    @GetMapping("/profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> getMyProfile(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", user.getId());
        body.put("fullName", user.getFullName());
        body.put("email", user.getEmail());
        body.put("phone", user.getPhone());
        body.put("role", user.getRole());
        boolean hasCommunity = user.getCommunity() != null && user.getCommunity().getId() != null;
        body.put("hasResidentialCommunity", hasCommunity);
        body.put("communityId", hasCommunity ? user.getCommunity().getId() : null);
        body.put("communityName", hasCommunity ? user.getCommunity().getName() : null);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/memberships")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> getMyMemberships(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<Map<String, Object>> residential = new ArrayList<>();
        if (user.getCommunity() != null && user.getCommunity().getId() != null) {
            Map<String, Object> society = new LinkedHashMap<>();
            society.put("type", "RESIDENTIAL_COMMUNITY");
            society.put("id", user.getCommunity().getId());
            society.put("name", user.getCommunity().getName());
            society.put("role", user.getRole());
            society.put("status", Boolean.TRUE.equals(user.getIsActive()) ? "ACTIVE" : "INACTIVE");
            residential.add(society);
        }

        List<SocialCircleMember> activeCircles = circleMemberRepository.findByUser_IdAndStatus(user.getId(), "ACTIVE");
        List<Map<String, Object>> circles = new ArrayList<>();
        for (SocialCircleMember m : activeCircles) {
            String circleName = circleRepository.findByIdAndDeletedAtIsNull(m.getCircleId())
                    .map(SocialCircle::getName)
                    .orElse("Circle #" + m.getCircleId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", "SOCIAL_CIRCLE");
            row.put("circleId", m.getCircleId());
            row.put("communityId", m.getCommunityId());
            row.put("name", circleName);
            row.put("role", m.getRoleCode());
            row.put("isExternal", Boolean.TRUE.equals(m.getIsExternal()));
            row.put("status", m.getStatus());
            row.put("joinedAt", m.getJoinedAt());
            circles.add(row);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("hasResidentialCommunity", !residential.isEmpty());
        response.put("residentialCommunities", residential);
        response.put("socialCircles", circles);
        response.put("generatedAt", Instant.now().toString());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/activity")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> getMyActivity(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<InvitationResponse> pendingInvitations = socialHubCircleService.listMyInvitations(user);
        List<Map<String, Object>> freshOrders = freshOrderRouterService.getMyFreshOrders(user.getId());
        List<SocialCircleMember> activeCircles = circleMemberRepository.findByUser_IdAndStatus(user.getId(), "ACTIVE");
        List<OpenPlayParticipant> joinedPlay = openPlayParticipantRepository.findByUserIdOrderByJoinedAtDesc(user.getId());
        List<Map<String, Object>> openPlaySessions = new ArrayList<>();
        for (OpenPlayParticipant p : joinedPlay) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("sessionId", p.getSessionId());
            row.put("joinedAt", p.getJoinedAt());
            row.put("confirmed", Boolean.TRUE.equals(p.getConfirmed()));
            openPlaySessionRepository.findById(p.getSessionId()).ifPresent(s -> {
                row.put("sport", s.getSport());
                row.put("skillLevel", s.getSkillLevel());
                row.put("sessionDate", s.getSessionDate());
                row.put("startTime", s.getStartTime());
                row.put("endTime", s.getEndTime());
                row.put("status", s.getStatus());
            });
            openPlaySessions.add(row);
        }
        long savedAddressCount = userAddressRepository.countByUserId(user.getId());

        List<EventActivityRegistration> eventRegs = eventActivityRegistrationRepository.findByUserIdOrderByRegisteredAtDesc(user.getId());
        List<Map<String, Object>> eventRegistrations = new ArrayList<>();
        for (EventActivityRegistration reg : eventRegs) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", reg.getId());
            row.put("communityId", reg.getCommunityId());
            row.put("programId", reg.getProgram() != null ? reg.getProgram().getId() : null);
            row.put("title", reg.getProgram() != null ? reg.getProgram().getTitle() : reg.getPrimaryName());
            row.put("headCount", reg.getHeadCount());
            row.put("status", reg.getStatus() != null ? reg.getStatus().name() : null);
            row.put("registeredAt", reg.getRegisteredAt());
            eventRegistrations.add(row);
        }

        List<ResourceBooking> rawBookings = resourceBookingRepository.findByBookedByIdOrderByBookingDateDescStartTimeDesc(user.getId());
        List<Map<String, Object>> facilityBookings = new ArrayList<>();
        for (ResourceBooking booking : rawBookings) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", booking.getId());
            row.put("bookingNumber", booking.getBookingNumber());
            row.put("resourceName", booking.getResource() != null ? booking.getResource().getName() : null);
            row.put("bookingDate", booking.getBookingDate());
            row.put("startTime", booking.getStartTime());
            row.put("endTime", booking.getEndTime());
            row.put("status", booking.getStatus() != null ? booking.getStatus().name() : null);
            facilityBookings.add(row);
        }

        List<Map<String, Object>> schoolEnquiries = List.of();
        if (jdbcTemplate != null && ((user.getEmail() != null && !user.getEmail().isBlank())
                || (user.getPhone() != null && !user.getPhone().isBlank()))) {
            try {
                schoolEnquiries = jdbcTemplate.queryForList(
                        "SELECT * FROM manacommunity.education_applicant_enquiries(?,?)",
                        user.getEmail(), user.getPhone());
            } catch (Exception ignored) {
                schoolEnquiries = List.of();
            }
        }

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("pendingInvitations", pendingInvitations.size());
        counts.put("activeCircles", activeCircles.size());
        counts.put("freshOrders", freshOrders.size());
        counts.put("openPlaySessions", openPlaySessions.size());
        counts.put("eventRegistrations", eventRegistrations.size());
        counts.put("facilityBookings", facilityBookings.size());
        counts.put("schoolEnquiries", schoolEnquiries.size());
        counts.put("savedAddresses", savedAddressCount);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("counts", counts);
        response.put("pendingInvitations", pendingInvitations);
        response.put("freshOrders", freshOrders);
        response.put("openPlaySessions", openPlaySessions);
        response.put("eventRegistrations", eventRegistrations);
        response.put("facilityBookings", facilityBookings);
        response.put("schoolEnquiries", schoolEnquiries);
        response.put("generatedAt", Instant.now().toString());
        return ResponseEntity.ok(response);
    }
}
