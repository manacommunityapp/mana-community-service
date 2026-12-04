package com.manacommunity.api.communityops.manager;

import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Community Manager Dashboard")
@RestController
@RequestMapping("/api/community/manager")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','COMMUNITY_MGMT_ADMIN')")
@RequiredArgsConstructor
public class CommunityManagerController {

    private final CommunityManagerService managerService;

    @GetMapping("/snapshot")
    public ResponseEntity<ApiResponse<CommunityManagerSnapshot>> getSnapshot(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long authorizedCommunityId = resolveAuthorizedCommunityId(principal, communityId);
        return ResponseEntity.ok(ApiResponse.ok(managerService.getSnapshot(authorizedCommunityId)));
    }

    @PostMapping("/snapshot/refresh")
    public ResponseEntity<ApiResponse<CommunityManagerSnapshot>> refreshSnapshot(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long authorizedCommunityId = resolveAuthorizedCommunityId(principal, communityId);
        return ResponseEntity.ok(ApiResponse.ok(managerService.refreshSnapshot(authorizedCommunityId)));
    }

    private Long resolveAuthorizedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required");
        }
        boolean isSuperAdmin = principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        if (isSuperAdmin && requestedCommunityId != null) {
            return requestedCommunityId;
        }
        Long callerCommunityId = principal.getCommunityId();
        if (callerCommunityId == null) {
            throw new AccessDeniedException("Caller has no assigned community");
        }
        if (requestedCommunityId != null && !requestedCommunityId.equals(callerCommunityId)) {
            throw new AccessDeniedException("Access denied for this community");
        }
        return callerCommunityId;
    }
}
