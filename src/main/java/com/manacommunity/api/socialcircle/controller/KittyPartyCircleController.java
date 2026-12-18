package com.manacommunity.api.socialcircle.controller;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.socialcircle.dto.KittyPartyCircleDtos.*;
import com.manacommunity.api.socialcircle.service.KittyPartyCircleService;
import com.manacommunity.api.socialhub.service.SocialHubCompatibilityFacade;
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

@RestController
@RequestMapping("/api/v1/kitty-circles")
@RequiredArgsConstructor
public class KittyPartyCircleController {

    private final KittyPartyCircleService circleService;
    private final LoggedInUserService loggedInUserService;
    private final SocialHubCompatibilityFacade compatibilityFacade;

    @PostMapping
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleResponse> createCircle(
            @Valid @RequestBody CreateCircleRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        CircleResponse response = circleService.createCircle(user, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/my")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Page<CircleResponse>> getMyCircles(
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(compatibilityFacade.getKittyMyCircles(
                user, pageable, () -> circleService.getCirclesForUser(user.getId(), pageable)));
    }

    @GetMapping("/discover")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Page<CircleResponse>> discoverCircles(
            @RequestParam(required = false) String categoryCode,
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null || user.getCommunity().getId() == null) {
            throw new IllegalStateException("User does not belong to an active community");
        }
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(compatibilityFacade.discoverKittyCircles(
                user, categoryCode, pageable,
                () -> circleService.discoverCircles(communityId, categoryCode, pageable)));
    }

    @GetMapping("/{circleId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleResponse> getCircleDetails(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(compatibilityFacade.getKittyCircleDetails(
                user, circleId, () -> circleService.getCircleDetails(circleId, user)));
    }

    @GetMapping("/{circleId}/members")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<MemberResponse>> getCircleMembers(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(circleService.getCircleMembers(circleId, user));
    }

    @PostMapping("/{circleId}/join")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> requestToJoin(
            @PathVariable Long circleId,
            @Valid @RequestBody(required = false) JoinRequestPayload payload,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        circleService.requestToJoin(circleId, user, payload);
        return ResponseEntity.ok(Map.of("success", true, "message", "Join request submitted"));
    }

    @GetMapping("/{circleId}/join-requests")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<JoinRequestResponse>> getPendingJoinRequests(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(circleService.getPendingJoinRequests(circleId, user));
    }

    @PostMapping("/{circleId}/join-requests/{requestId}/approve")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> approveJoinRequest(
            @PathVariable Long circleId,
            @PathVariable Long requestId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        circleService.approveJoinRequest(circleId, requestId, user);
        return ResponseEntity.ok(Map.of("success", true, "message", "Join request approved"));
    }

    @PostMapping("/{circleId}/invitations")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> inviteMember(
            @PathVariable Long circleId,
            @Valid @RequestBody InviteRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        String token = circleService.inviteMember(circleId, user, request);
        return ResponseEntity.ok(Map.of("success", true, "inviteToken", token));
    }

    @PostMapping("/invitations/accept")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> acceptInvitation(
            @Valid @RequestBody AcceptInvitationRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        circleService.acceptInvitation(request.getInviteToken().trim(), user);
        return ResponseEntity.ok(Map.of("success", true, "message", "Invitation accepted"));
    }
}
