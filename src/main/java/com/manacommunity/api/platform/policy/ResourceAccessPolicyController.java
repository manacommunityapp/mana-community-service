package com.manacommunity.api.platform.policy;

import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/resource-policies")
@RequiredArgsConstructor
public class ResourceAccessPolicyController {

    private final ResourceAccessPolicyService service;

    public record UpsertPolicyRequest(
            Long ownerCommunityId,
            String visibilityTier,
            Boolean allowExternal,
            Integer maxExternal,
            String allowedCities,
            String allowedPincodes
    ) {}

    @GetMapping("/{resourceType}/{resourceId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','SOCIETY_ADMIN')")
    public ResponseEntity<Map<String, Object>> getPolicy(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String resourceType,
            @PathVariable Long resourceId
    ) {
        boolean superAdmin = isSuperAdmin(principal);
        return service.getPolicy(resourceType, resourceId)
                .map(policy -> {
                    if (!superAdmin && (principal.getCommunityId() == null
                            || !principal.getCommunityId().equals(policy.getOwnerCommunityId()))) {
                        throw new AccessDeniedException("Not authorized to view another community's policy");
                    }
                    return ResponseEntity.ok(toResponse(policy));
                })
                .orElseGet(() -> ResponseEntity.ok(Map.of(
                        "resourceType", ResourceAccessPolicyService.normalizeType(resourceType),
                        "resourceId", resourceId,
                        "visibilityTier", ResourceAccessPolicy.TIER_COMMUNITY_ONLY,
                        "allowExternal", false,
                        "configured", false
                )));
    }

    @PutMapping("/{resourceType}/{resourceId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','SOCIETY_ADMIN')")
    public ResponseEntity<Map<String, Object>> upsertPolicy(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String resourceType,
            @PathVariable Long resourceId,
            @RequestBody UpsertPolicyRequest request
    ) {
        boolean superAdmin = isSuperAdmin(principal);
        Long ownerCommunityId = superAdmin && request.ownerCommunityId() != null
                ? request.ownerCommunityId()
                : principal.getCommunityId();
        ResourceAccessPolicy saved = service.upsert(
                resourceType,
                resourceId,
                ownerCommunityId,
                principal.getCommunityId(),
                superAdmin,
                request.visibilityTier(),
                request.allowExternal(),
                request.maxExternal(),
                request.allowedCities(),
                request.allowedPincodes()
        );
        return ResponseEntity.ok(toResponse(saved));
    }

    private static boolean isSuperAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()) || "SUPER_ADMIN".equals(a.getAuthority()));
    }

    private static Map<String, Object> toResponse(ResourceAccessPolicy p) {
        return Map.ofEntries(
                Map.entry("id", p.getId()),
                Map.entry("resourceType", p.getResourceType()),
                Map.entry("resourceId", p.getResourceId()),
                Map.entry("ownerCommunityId", p.getOwnerCommunityId() != null ? p.getOwnerCommunityId() : ""),
                Map.entry("visibilityTier", p.getVisibilityTier()),
                Map.entry("allowExternal", Boolean.TRUE.equals(p.getAllowExternal())),
                Map.entry("maxExternal", p.getMaxExternal() != null ? p.getMaxExternal() : ""),
                Map.entry("allowedCities", p.getAllowedCities() != null ? p.getAllowedCities() : ""),
                Map.entry("allowedPincodes", p.getAllowedPincodes() != null ? p.getAllowedPincodes() : ""),
                Map.entry("updatedAt", p.getUpdatedAt() != null ? p.getUpdatedAt().toString() : ""),
                Map.entry("configured", true)
        );
    }
}
