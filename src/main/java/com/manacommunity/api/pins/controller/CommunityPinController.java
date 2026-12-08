package com.manacommunity.api.pins.controller;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.pins.dto.CommunityPinDto;
import com.manacommunity.api.pins.dto.CreatePinRequest;
import com.manacommunity.api.pins.service.CommunityPinService;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Community Pins", description = "Ephemeral hyperlocal micro-broadcasts and alerts with auto-expiry")
@Slf4j
@RestController
@RequestMapping("/api/communities/{communityId}/pins")
@RequiredArgsConstructor
public class CommunityPinController {

    private final CommunityPinService pinService;
    private final LoggedInUserService loggedInUserService;

    @Operation(summary = "Get active community pins", description = "Returns active non-expired pins for the given community")
    @GetMapping
    @ModuleRequired(ModuleConstants.MODULE_COMMUNITY_PINS)
    public ResponseEntity<ApiResponse<List<CommunityPinDto>>> getPins(
            @PathVariable Long communityId,
            @RequestParam(required = false) String category,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertCommunityAccess(communityId, principal, "You may only view pins within your own community");
        List<CommunityPinDto> pins = pinService.getActivePins(communityId, category);
        return ResponseEntity.ok(ApiResponse.ok(pins));
    }

    @Operation(summary = "Create a community pin", description = "Creates a new ephemeral pin that auto-expires after a duration")
    @PostMapping
    @ModuleRequired(ModuleConstants.MODULE_COMMUNITY_PINS)
    public ResponseEntity<ApiResponse<CommunityPinDto>> createPin(
            @PathVariable Long communityId,
            @Valid @RequestBody CreatePinRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = assertCommunityAccess(communityId, principal, "You may only post pins within your own community");
        CommunityPinDto pin = pinService.createPin(communityId, caller, request);
        return ResponseEntity.ok(ApiResponse.ok(pin));
    }

    @Operation(summary = "Close a community pin", description = "Marks a pin as closed early by author or admin")
    @PostMapping("/{pinId}/close")
    @ModuleRequired(ModuleConstants.MODULE_COMMUNITY_PINS)
    public ResponseEntity<ApiResponse<CommunityPinDto>> closePin(
            @PathVariable Long communityId,
            @PathVariable Long pinId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = assertCommunityAccess(communityId, principal, "You may only manage pins within your own community");
        CommunityPinDto pin = pinService.closePin(pinId, communityId, caller);
        return ResponseEntity.ok(ApiResponse.ok(pin));
    }

    @Operation(summary = "Like a community pin", description = "Increments like count for the pin")
    @PostMapping("/{pinId}/like")
    @ModuleRequired(ModuleConstants.MODULE_COMMUNITY_PINS)
    public ResponseEntity<ApiResponse<CommunityPinDto>> likePin(
            @PathVariable Long communityId,
            @PathVariable Long pinId,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertCommunityAccess(communityId, principal, "You may only like pins within your own community");
        CommunityPinDto pin = pinService.toggleLike(pinId, communityId);
        return ResponseEntity.ok(ApiResponse.ok(pin));
    }

    private AppUser assertCommunityAccess(Long communityId, UserPrincipal principal, String message) {
        AppUser caller = loggedInUserService.resolve(principal);
        if (caller.hasRole("SUPER_ADMIN")) {
            return caller;
        }
        Long activeCommunityId = principal != null && principal.getCommunityId() != null
                ? principal.getCommunityId()
                : (caller.getCommunity() != null ? caller.getCommunity().getId() : null);
        if (!communityId.equals(activeCommunityId)) {
            throw new org.springframework.security.access.AccessDeniedException(message);
        }
        return caller;
    }
}
