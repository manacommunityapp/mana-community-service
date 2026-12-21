package com.manacommunity.api.controller;

import com.manacommunity.api.dto.CommunityModuleBulkRequest;
import com.manacommunity.api.dto.CommunityModuleResponse;
import com.manacommunity.api.dto.ModuleCatalogResponse;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/community-modules")
@RequiredArgsConstructor
public class CommunityModuleController {

    private final CommunityModuleService communityModuleService;

    @GetMapping("/catalog")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ModuleCatalogResponse> getCatalog() {
        return ResponseEntity.ok(communityModuleService.getCatalog());
    }

    @GetMapping("/{communityId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<List<CommunityModuleResponse>> getModules(@PathVariable Long communityId,
                                                                         @AuthenticationPrincipal UserPrincipal principal) {
        requireCommunityScope(communityId, principal);
        return ResponseEntity.ok(communityModuleService.getModulesForCommunity(communityId));
    }

    @GetMapping("/{communityId}/keys")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<String>> getEnabledKeys(@PathVariable Long communityId,
                                                       @AuthenticationPrincipal UserPrincipal principal) {
        requireCommunityScope(communityId, principal);
        return ResponseEntity.ok(communityModuleService.getEnabledModuleKeys(communityId));
    }

    @PutMapping("/{communityId}/toggle")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<CommunityModuleResponse> toggleModule(
            @PathVariable Long communityId,
            @RequestBody Map<String, Object> body) {
        String moduleKey = (String) body.get("moduleKey");
        boolean enabled = (Boolean) body.getOrDefault("enabled", true);
        return ResponseEntity.ok(communityModuleService.toggleModule(communityId, moduleKey, enabled));
    }

    @PostMapping("/bulk")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<CommunityModuleResponse>> bulkUpdate(
            @Valid @RequestBody CommunityModuleBulkRequest request) {
        return ResponseEntity.ok(communityModuleService.bulkUpdate(request));
    }

    @PostMapping("/{communityId}/initialize")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Void> initializeModules(@PathVariable Long communityId) {
        communityModuleService.initializeModulesForCommunity(communityId);
        return ResponseEntity.ok().build();
    }

    private void requireCommunityScope(Long communityId, UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required");
        }
        boolean superAdmin = principal.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_SUPER_ADMIN".equals(authority.getAuthority()));
        if (!superAdmin && !communityId.equals(principal.getCommunityId())) {
            throw new AccessDeniedException("Community module access denied");
        }
    }
}
