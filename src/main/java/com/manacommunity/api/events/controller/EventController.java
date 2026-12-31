package com.manacommunity.api.events.controller;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.events.dto.DashboardAnalyticsResponse;
import com.manacommunity.api.events.dto.DashboardStatsResponse;
import com.manacommunity.api.events.dto.EventRegistrationRequest;
import com.manacommunity.api.events.dto.EventRequest;
import com.manacommunity.api.events.dto.EventResponse;
import com.manacommunity.api.events.dto.PendingActionItemDto;
import com.manacommunity.api.events.dto.RegistrationResponse;
import com.manacommunity.api.events.service.EventService;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/api/v1/events", "/api/events", "/events"})
@RequiredArgsConstructor
public class EventController {

    private final EventService eventService;
    private final LoggedInUserService loggedInUserService;
    private final CommunityRepository communityRepository;

    @GetMapping({"", "/dashboard-preview"})
    @PreAuthorize("hasAnyRole('USER','RESIDENT','OWNER','TENANT','MEMBER','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard', 'View Event Schedule')")
    public ResponseEntity<List<EventResponse>> getUpcomingEvents(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId != null ? communityId : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : null);
        if (targetCommunityId == null && !AccessRules.isPlatformAdmin(user)) {
            return ResponseEntity.ok(List.of()); // a personal account: public events are in Explore
        }
        if (communityId != null) {
            AccessRules.requireCallersSociety(communityId, "Society");
        }
        Long userId = user != null ? user.getId() : null;
        return ResponseEntity.ok(eventService.getUpcomingEvents(targetCommunityId, type, userId));
    }

    @GetMapping("/all")
    @PreAuthorize("hasAnyRole('USER','RESIDENT','OWNER','TENANT','MEMBER','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard', 'View Event Schedule')")
    public ResponseEntity<List<EventResponse>> getAllEvents(
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId != null ? communityId : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : null);
        if (targetCommunityId == null && !AccessRules.isPlatformAdmin(user)) {
            return ResponseEntity.ok(List.of()); // a personal account: public events are in Explore
        }
        if (communityId != null) {
            AccessRules.requireCallersSociety(communityId, "Society");
        }
        Long userId = user != null ? user.getId() : null;
        return ResponseEntity.ok(eventService.getAllEvents(targetCommunityId, userId));
    }

    @GetMapping("/mine")
    @PreAuthorize("hasAnyRole('USER','RESIDENT','OWNER','TENANT','MEMBER','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard', 'Register Event')")
    public ResponseEntity<List<EventResponse>> getMyEvents(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(eventService.getMyEvents(user.getId()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('USER','RESIDENT','OWNER','TENANT','MEMBER','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard', 'View Event Schedule')")
    public ResponseEntity<EventResponse> getById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(eventService.getById(id, user.getId()));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('Create Event', 'Create/Edit Event Schedule', 'Manage Event Dashboard')")
    public ResponseEntity<EventResponse> create(
            @Valid @RequestBody EventRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long activeCommunityId = principal != null && principal.getCommunityId() != null
                ? principal.getCommunityId()
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : null);
        Community targetCommunity = user != null ? user.getCommunity() : null;
        if (activeCommunityId != null
                && (targetCommunity == null || !activeCommunityId.equals(targetCommunity.getId()))) {
            targetCommunity = communityRepository.findById(activeCommunityId)
                    .orElseThrow(() -> new ResourceNotFoundException("Community", activeCommunityId));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(eventService.create(req, user, targetCommunity));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('Create Event', 'Create/Edit Event Schedule', 'Manage Event Dashboard')")
    public ResponseEntity<EventResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody EventRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(eventService.update(id, req, user != null ? user.getId() : null));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('Create Event', 'Delete Event Schedule', 'Manage Event Dashboard', 'Delete Event')")
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        eventService.delete(id, user);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/dashboard/stats")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard')")
    public ResponseEntity<DashboardStatsResponse> getDashboardStats(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user != null && user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId == null) return ResponseEntity.ok(DashboardStatsResponse.builder().build());
        return ResponseEntity.ok(eventService.getDashboardStats(communityId));
    }

    @GetMapping("/dashboard/analytics")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard')")
    public ResponseEntity<DashboardAnalyticsResponse> getDashboardAnalytics(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user != null && user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId == null) return ResponseEntity.ok(DashboardAnalyticsResponse.builder().build());
        return ResponseEntity.ok(eventService.getDashboardAnalytics(communityId));
    }

    @GetMapping("/dashboard/pending-actions")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard')")
    public ResponseEntity<List<PendingActionItemDto>> getPendingActionItems(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user != null && user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(eventService.getPendingActionItems(communityId));
    }

    @GetMapping("/{id}/registrations")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Registration', 'Manage Event Registration')")
    public ResponseEntity<List<RegistrationResponse>> getEventRegistrations(
            @PathVariable Long id) {
        return ResponseEntity.ok(eventService.getEventRegistrations(id));
    }

    @PutMapping("/registrations/{regId}/confirm")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('Create Event', 'Manage Event Registration')")
    public ResponseEntity<RegistrationResponse> confirmRegistration(
            @PathVariable Long regId) {
        return ResponseEntity.ok(eventService.confirmRegistration(regId));
    }

    @PutMapping("/registrations/{regId}/reject")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('Create Event', 'Manage Event Registration')")
    public ResponseEntity<RegistrationResponse> rejectRegistration(
            @PathVariable Long regId) {
        return ResponseEntity.ok(eventService.rejectRegistration(regId));
    }

    @PutMapping("/registrations/{regId}/check-in")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN','GUARD','SECURITY','STAFF') or hasAnyAuthority('Create Event', 'Manage Event Registration', 'View Events', 'View Event People')")
    public ResponseEntity<RegistrationResponse> toggleCheckIn(
            @PathVariable Long regId,
            @RequestParam(defaultValue = "true") boolean checkedIn) {
        return ResponseEntity.ok(eventService.toggleCheckIn(regId, checkedIn));
    }

    @PostMapping("/{id}/register")
    @PreAuthorize("hasAnyRole('USER','RESIDENT','OWNER','TENANT','MEMBER','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('Register Event', 'View Events')")
    public ResponseEntity<EventResponse> register(
            @PathVariable Long id,
            @RequestBody(required = false) EventRegistrationRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long homeCommunityId = user != null && user.getCommunity() != null ? user.getCommunity().getId() : null;
        Long activeCommunityId = principal != null ? principal.getCommunityId() : null;
        if (activeCommunityId != null && !activeCommunityId.equals(homeCommunityId)) {
            return ResponseEntity.ok(eventService.register(id, user, req, activeCommunityId));
        }
        return ResponseEntity.ok(eventService.register(id, user, req));
    }

    @DeleteMapping("/{id}/register")
    @PreAuthorize("hasAnyRole('USER','RESIDENT','OWNER','TENANT','MEMBER','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('Register Event', 'View Events')")
    public ResponseEntity<EventResponse> unregister(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(eventService.unregister(id, user.getId()));
    }
}
