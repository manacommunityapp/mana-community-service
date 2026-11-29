package com.manacommunity.api.governance.controller;

import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import com.manacommunity.api.governance.service.CommunityBylawService;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * REST endpoints for reading and updating community-specific governance bylaws and rulebooks.
 */
@RestController
@RequestMapping("/api/governance/bylaws")
@RequiredArgsConstructor
public class CommunityBylawController {

    private final CommunityBylawService bylawService;

    @GetMapping
    public ResponseEntity<ApiResponse<CommunityBylawConfig>> getBylaws(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long resolvedCommunityId = communityId != null ? communityId
                : (principal != null ? principal.getCommunityId() : 1L);
        return ResponseEntity.ok(ApiResponse.ok(bylawService.getOrCreateDefault(resolvedCommunityId)));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<CommunityBylawConfig>> updateBylaws(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestBody CommunityBylawConfig patch) {
        Long resolvedCommunityId = communityId != null ? communityId
                : (principal != null ? principal.getCommunityId() : 1L);
        Long actorUserId = principal != null ? principal.getUserId() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                bylawService.updateBylaws(resolvedCommunityId, actorUserId, patch)));
    }
}
