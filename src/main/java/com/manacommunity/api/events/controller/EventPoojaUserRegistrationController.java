package com.manacommunity.api.events.controller;

import com.manacommunity.api.events.dto.AdminPoojaRegistrationRequest;
import com.manacommunity.api.events.dto.EventUserSearchResult;
import com.manacommunity.api.events.dto.PoojaRegistrationSummaryResponse;
import com.manacommunity.api.events.dto.PoojaRescheduleRequest;
import com.manacommunity.api.events.entity.EventPoojaBookingParticipant;
import com.manacommunity.api.events.entity.EventPoojaUserRegistration;
import com.manacommunity.api.events.service.EventPoojaUserRegistrationService;
import com.manacommunity.api.exception.ResourceNotFoundException;
import jakarta.validation.Valid;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/api/events/pooja-registrations", "/events/pooja-registrations"})
public class EventPoojaUserRegistrationController {

    private final EventPoojaUserRegistrationService service;
    private final LoggedInUserService loggedInUserService;
    private final AppUserRepository userRepository;

    public EventPoojaUserRegistrationController(
            EventPoojaUserRegistrationService service,
            LoggedInUserService loggedInUserService,
            AppUserRepository userRepository) {
        this.service = service;
        this.loggedInUserService = loggedInUserService;
        this.userRepository = userRepository;
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EventPoojaUserRegistration> createRegistration(
            @RequestBody EventPoojaUserRegistration registration,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "X-Community-Id", required = false) Long communityId,
            @RequestParam(value = "adminOverride", required = false, defaultValue = "false") boolean adminOverride,
            @RequestParam(value = "targetUserId", required = false) Long targetUserId) {
        AppUser caller = loggedInUserService.resolve(principal);
        if (communityId == null && principal != null && principal.getCommunityId() != null) {
            communityId = principal.getCommunityId();
        }
        if (communityId == null && caller != null && caller.getCommunity() != null) {
            communityId = caller.getCommunity().getId();
        }
        boolean isAdmin = caller != null && (
                caller.hasRole("ADMIN") || caller.hasRole("SUPER_ADMIN") ||
                caller.hasRole("COMMUNITY_ADMIN") || caller.hasRole("EVENT_ADMIN") || caller.hasRole("EVENTS_ADMIN") ||
                caller.hasRole("ROLE_ADMIN") || caller.hasRole("ROLE_SUPER_ADMIN") ||
                caller.hasRole("ROLE_COMMUNITY_ADMIN") || caller.hasRole("ROLE_EVENT_ADMIN") || caller.hasRole("ROLE_EVENTS_ADMIN"));
        // #3: When admin registers on behalf of a member, resolve the target user
        AppUser effectiveUser = caller;
        if (adminOverride && isAdmin && targetUserId != null) {
            effectiveUser = userRepository.findById(targetUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("AppUser", targetUserId));
        }
        EventPoojaUserRegistration created = service.createRegistration(registration, effectiveUser, communityId, adminOverride && isAdmin);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Admin-only: register a specific member for a Pooja slot on their behalf.
     * Always runs with adminOverride=true (capacity and duplicate checks bypassed).
     * targetUserId and overrideReason are part of the request body — nothing sensitive leaks into query params.
     *
     * POST /api/events/pooja-registrations/admin-create
     */
    @PostMapping("/admin-create")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<EventPoojaUserRegistration> adminCreateRegistration(
            @RequestBody @Valid AdminPoojaRegistrationRequest req,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "X-Community-Id", required = false) Long communityId) {

        AppUser caller = loggedInUserService.resolve(principal);
        if (communityId == null && principal != null && principal.getCommunityId() != null) {
            communityId = principal.getCommunityId();
        }
        if (communityId == null && caller != null && caller.getCommunity() != null) {
            communityId = caller.getCommunity().getId();
        }

        AppUser targetUser = userRepository.findById(req.getTargetUserId())
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", req.getTargetUserId()));

        EventPoojaUserRegistration registration = req.toRegistration();
        EventPoojaUserRegistration created = service.createRegistration(registration, targetUser, communityId, true);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Admin-only: search members by name within a community so the UI can populate a user-selection picker
     * before calling /admin-create.
     *
     * GET /api/events/pooja-registrations/admin/user-search?q=Ramesh&communityId=3
     */
    @GetMapping("/admin/user-search")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<List<EventUserSearchResult>> searchUsers(
            @RequestParam(value = "q", defaultValue = "") String query,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        if (communityId == null && principal != null && principal.getCommunityId() != null) {
            communityId = principal.getCommunityId();
        }
        if (communityId == null) {
            AppUser caller = loggedInUserService.resolve(principal);
            if (caller != null && caller.getCommunity() != null) {
                communityId = caller.getCommunity().getId();
            }
        }
        if (communityId == null) {
            return ResponseEntity.badRequest().build();
        }
        List<AppUser> users = userRepository.findByCommunityIdAndFullNameContainingIgnoreCase(communityId, query);
        return ResponseEntity.ok(users.stream().map(EventUserSearchResult::of).toList());
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<EventPoojaUserRegistration>> getAllRegistrations(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "X-Community-Id", required = false) Long communityId,
            @RequestParam(value = "poojaSevaId", required = false) Long poojaSevaId) {
        if (communityId == null && principal != null && principal.getCommunityId() != null) {
            communityId = principal.getCommunityId();
        }
        AppUser user = loggedInUserService.resolve(principal);
        if (communityId == null && user != null && user.getCommunity() != null) {
            communityId = user.getCommunity().getId();
        }
        boolean isAdmin = user != null && (
                user.hasRole("ADMIN") || user.hasRole("SUPER_ADMIN") ||
                user.hasRole("COMMUNITY_ADMIN") || user.hasRole("EVENT_ADMIN") || user.hasRole("EVENTS_ADMIN") ||
                user.hasRole("ROLE_ADMIN") || user.hasRole("ROLE_SUPER_ADMIN") ||
                user.hasRole("ROLE_COMMUNITY_ADMIN") || user.hasRole("ROLE_EVENT_ADMIN") || user.hasRole("ROLE_EVENTS_ADMIN"));
        // An administrator sees every booking of their own society, not of whichever one the header names.
        if (user != null && !(isAdmin && AccessRules.isEventStaffOf(communityId))) {
            return ResponseEntity.ok(service.getMyRegistrations(user, communityId));
        }
        return ResponseEntity.ok(service.getRegistrationsByCommunity(communityId, poojaSevaId));
    }

    /**
     * Lightweight summary endpoint: Returns only the required fields for the Pooja & Seva management page table/overview,
     * reducing network payload and database entity serialization overhead.
     *
     * GET /api/events/pooja-registrations/summary
     */
    @GetMapping("/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<PoojaRegistrationSummaryResponse>> getRegistrationSummaries(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "X-Community-Id", required = false) Long communityId,
            @RequestParam(value = "poojaSevaId", required = false) Long poojaSevaId) {
        if (communityId == null && principal != null && principal.getCommunityId() != null) {
            communityId = principal.getCommunityId();
        }
        AppUser user = loggedInUserService.resolve(principal);
        if (communityId == null && user != null && user.getCommunity() != null) {
            communityId = user.getCommunity().getId();
        }
        return ResponseEntity.ok(service.getRegistrationSummaries(user, communityId, poojaSevaId));
    }

    /**
     * Fetch the devotee / participant rows for a specific Pooja registration on demand.
     *
     * GET /api/events/pooja-registrations/{id}/participants
     */
    @GetMapping("/{id}/participants")
    public ResponseEntity<List<EventPoojaBookingParticipant>> getParticipants(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getParticipantsByRegistrationId(id, user));
    }

    @GetMapping("/my")
    public ResponseEntity<List<EventPoojaUserRegistration>> getMyRegistrations(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "X-Community-Id", required = false) Long communityId) {
        AppUser user = loggedInUserService.resolve(principal);
        if (communityId == null && principal != null && principal.getCommunityId() != null) {
            communityId = principal.getCommunityId();
        }
        if (communityId == null && user != null && user.getCommunity() != null) {
            communityId = user.getCommunity().getId();
        }
        return ResponseEntity.ok(service.getMyRegistrations(user, communityId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<EventPoojaUserRegistration> getRegistrationById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getRegistrationById(id, user));
    }

    @PutMapping("/{id}")
    public ResponseEntity<EventPoojaUserRegistration> updateRegistration(
            @PathVariable Long id,
            @RequestBody EventPoojaUserRegistration patch,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        EventPoojaUserRegistration updated = service.updateRegistration(id, patch, user);
        return ResponseEntity.ok(updated);
    }

    @PostMapping("/{id}/reschedule")
    public ResponseEntity<EventPoojaUserRegistration> rescheduleRegistration(
            @PathVariable Long id,
            @RequestBody @Valid PoojaRescheduleRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        EventPoojaUserRegistration updated = service.reschedule(id, req.getNewScheduleId(), req.getIdempotencyKey(), user);
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> cancelOrDeleteRegistration(
            @PathVariable Long id,
            @RequestParam(value = "permanent", required = false, defaultValue = "false") boolean permanent,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (permanent) {
            service.deleteRegistration(id, user);
        } else {
            service.cancelRegistration(id, user);
        }
        return ResponseEntity.noContent().build();
    }
}
