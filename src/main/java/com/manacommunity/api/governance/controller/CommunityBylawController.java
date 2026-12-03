package com.manacommunity.api.governance.controller;

import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import com.manacommunity.api.governance.service.CommunityBylawService;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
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
        Long resolvedCommunityId = resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(ApiResponse.ok(bylawService.getOrCreateDefault(resolvedCommunityId)));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<CommunityBylawConfig>> updateBylaws(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestBody CommunityBylawConfig patch) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        boolean isStaff = principal.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .anyMatch(a -> "ROLE_ADMIN".equals(a) || "ROLE_COMMUNITY_ADMIN".equals(a)
                        || "ROLE_COMMITTEE_MEMBER".equals(a) || "ROLE_SUPER_ADMIN".equals(a));
        if (!isStaff) {
            throw new AccessDeniedException("Community governance staff privileges required to update bylaws.");
        }
        Long resolvedCommunityId = resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(ApiResponse.ok(
                bylawService.updateBylaws(resolvedCommunityId, principal.getUserId(), patch)));
    }

    private Long resolveScopedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        boolean isSuperAdmin = principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        if (isSuperAdmin) {
            Long commId = requestedCommunityId != null ? requestedCommunityId : principal.getCommunityId();
            if (commId == null) throw new AccessDeniedException("Community context required.");
            return commId;
        }
        Long callerCommunityId = principal.getCommunityId();
        if (callerCommunityId == null) {
            throw new AccessDeniedException("No community is associated with this account.");
        }
        if (requestedCommunityId != null && !callerCommunityId.equals(requestedCommunityId)) {
            throw new AccessDeniedException("Cannot access or modify bylaws for another community.");
        }
        return callerCommunityId;
    }
}
