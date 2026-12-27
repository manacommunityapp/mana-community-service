package com.manacommunity.api.socialhub.controller;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.socialhub.config.SocialHubFeatureFlags;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.*;
import com.manacommunity.api.socialhub.service.SocialHubCircleService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Canonical Social Hub API. Legacy {@code /api/v1/social/**} group routes remain
 * mapped by {@code SocialGroupController}; static resource routes here take
 * precedence over its {@code /{id}} variable mappings.
 */
@RestController
@RequestMapping("/api/v1/social")
@RequiredArgsConstructor
public class SocialHubController {

    private final SocialHubCircleService circleService;
    private final LoggedInUserService loggedInUserService;
    private final SocialHubFeatureFlags featureFlags;

    private AppUser currentUser(UserPrincipal principal) {
        return loggedInUserService.resolve(principal);
    }

    private Long communityId(AppUser user) {
        if (user.getCommunity() == null || user.getCommunity().getId() == null) {
            throw new SecurityException("Verified community context is required");
        }
        return user.getCommunity().getId();
    }

    @GetMapping("/hub/bootstrap")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<HubBootstrapResponse> getHubBootstrap(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        return ResponseEntity.ok(circleService.getHubBootstrap(user));
    }

    @PostMapping("/circles")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleResponse> createCircle(
            @Valid @RequestBody CreateCircleRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.status(HttpStatus.CREATED).body(circleService.createCircle(user, request));
    }

    @GetMapping({"/circles", "/circles/discover"})
    public ResponseEntity<Page<CircleResponse>> discoverCircles(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String categoryCode,
            @RequestParam(required = false) String privacyType,
            @RequestParam(required = false) String capability,
            @RequestParam(required = false) String q,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        AppUser user = currentUser(principal);
        if (user.getCommunity() != null && user.getCommunity().getId() != null) {
            featureFlags.assertReadAllowed(user.getCommunity().getId());
        }
        return ResponseEntity.ok(circleService.discoverCircles(user, categoryCode, privacyType, capability, q, pageable));
    }

    @GetMapping("/me/circles")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Page<CircleResponse>> getMyCircles(
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertReadAllowed(communityId(user));
        return ResponseEntity.ok(circleService.getMyCircles(user, pageable));
    }

    @GetMapping("/circles/{circleId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleResponse> getCircle(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertReadAllowed(communityId(user));
        return ResponseEntity.ok(circleService.getCircleDetails(circleId, user));
    }

    @PatchMapping("/circles/{circleId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleResponse> updateCircle(
            @PathVariable Long circleId,
            @Valid @RequestBody UpdateCircleRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.ok(circleService.updateCircle(circleId, user, request));
    }

    @DeleteMapping("/circles/{circleId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Void> archiveCircle(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        circleService.archiveCircle(circleId, user);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/circles/{circleId}/capabilities")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<CapabilityResponse>> getCapabilities(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertReadAllowed(communityId(user));
        return ResponseEntity.ok(circleService.getCapabilities(circleId, user));
    }

    @PutMapping("/circles/{circleId}/capabilities")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<CapabilityResponse>> updateCapabilities(
            @PathVariable Long circleId,
            @Valid @RequestBody UpdateCapabilitiesRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.ok(circleService.updateCapabilities(circleId, user, request));
    }

    @PostMapping("/circles/{circleId}/provision-modules")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleResponse> provisionModules(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.ok(circleService.provisionModules(circleId, user));
    }

    @GetMapping("/circles/{circleId}/members")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<MemberResponse>> getMembers(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertReadAllowed(communityId(user));
        return ResponseEntity.ok(circleService.getMembers(circleId, user));
    }

    @PatchMapping("/circles/{circleId}/members/{userId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<MemberResponse> updateMember(
            @PathVariable Long circleId,
            @PathVariable Long userId,
            @Valid @RequestBody UpdateMemberRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.ok(circleService.updateMember(circleId, userId, user, request));
    }

    @DeleteMapping("/circles/{circleId}/members/{userId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Void> removeMember(
            @PathVariable Long circleId,
            @PathVariable Long userId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        circleService.removeMember(circleId, userId, user);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/circles/{circleId}/leave")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Boolean>> leaveCircle(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        circleService.leaveCircle(circleId, user);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/circles/{circleId}/transfer-ownership")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Boolean>> transferOwnership(
            @PathVariable Long circleId,
            @Valid @RequestBody TransferOwnershipRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        circleService.transferOwnership(circleId, user, request);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/circles/{circleId}/join-requests")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<JoinRequestResponse> requestToJoin(
            @PathVariable Long circleId,
            @Valid @RequestBody(required = false) JoinRequestCreateRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.ok(circleService.requestToJoin(circleId, user, request));
    }

    @GetMapping("/circles/{circleId}/join-requests")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<JoinRequestResponse>> getJoinRequests(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertReadAllowed(communityId(user));
        return ResponseEntity.ok(circleService.getJoinRequests(circleId, user));
    }

    @PostMapping("/circles/{circleId}/join-requests/{requestId}/approve")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<JoinRequestResponse> approveJoinRequest(
            @PathVariable Long circleId,
            @PathVariable Long requestId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.ok(circleService.approveJoinRequest(circleId, requestId, user));
    }

    @PostMapping("/circles/{circleId}/join-requests/{requestId}/reject")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<JoinRequestResponse> rejectJoinRequest(
            @PathVariable Long circleId,
            @PathVariable Long requestId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.ok(circleService.rejectJoinRequest(circleId, requestId, user));
    }

    @PostMapping("/circles/{circleId}/invitations")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<InvitationCreatedResponse> inviteMember(
            @PathVariable Long circleId,
            @Valid @RequestBody InvitationCreateRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertWriteAllowed(communityId(user));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(circleService.inviteMember(circleId, user, request));
    }

    @PostMapping("/invitations/accept")
    public ResponseEntity<InvitationResponse> acceptInvitation(
            @Valid @RequestBody AcceptInvitationRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        // Standalone/external users have no community context; service enforces circle feature flag,
        // invitee identity binding, external-member policy, and capacity caps.
        AppUser user = currentUser(principal);
        return ResponseEntity.ok(circleService.acceptInvitation(request.getInviteToken(), user));
    }

    @GetMapping("/invitations")
    public ResponseEntity<List<InvitationResponse>> listMyInvitations(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        // Standalone/external users can list pending invitations bound to their account/phone/email;
        // service filters every item by the host circle's feature flag.
        AppUser user = currentUser(principal);
        return ResponseEntity.ok(circleService.listMyInvitations(user));
    }

    @GetMapping("/me/social-hub/dashboard")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<DashboardResponse> getDashboard(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertReadAllowed(communityId(user));
        return ResponseEntity.ok(circleService.getDashboard(user));
    }

    @GetMapping("/circles/{circleId}/analytics")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleAnalyticsResponse> getCircleAnalytics(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = currentUser(principal);
        featureFlags.assertReadAllowed(communityId(user));
        return ResponseEntity.ok(circleService.getCircleAnalytics(circleId, user));
    }
}
