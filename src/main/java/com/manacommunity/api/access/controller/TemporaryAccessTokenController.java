package com.manacommunity.api.access.controller;

import com.manacommunity.api.access.entity.TemporaryAccessToken;
import com.manacommunity.api.access.service.TemporaryAccessTokenService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/access/temp-passes")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class TemporaryAccessTokenController {

    private final TemporaryAccessTokenService service;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<TemporaryAccessToken> createPass(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CreatePassRequest request) {
        TemporaryAccessToken token = service.createPass(
                ErpTenantGuard.requireCommunityId(principal), ErpTenantGuard.requireUserId(principal),
                request.getPurpose(), request.getVisitorName(),
                request.getValidFrom(), request.getValidUntil(), request.getMaxUses());
        return ResponseEntity.status(HttpStatus.CREATED).body(token);
    }

    @GetMapping
    public ResponseEntity<List<TemporaryAccessToken>> getMyPasses(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getMyPasses(ErpTenantGuard.requireUserId(principal)));
    }

    @PostMapping("/verify")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','STAFF')")
    public ResponseEntity<TemporaryAccessToken> verifyPass(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, String> body) {
        Long expectedCommunityId = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.verifyPass(body.get("tokenCode"), expectedCommunityId));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revokePass(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        service.revokePass(
                id,
                ErpTenantGuard.requireUserId(principal),
                ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal),
                ErpTenantGuard.isCommunityStaff(principal),
                ErpTenantGuard.isSuperAdmin(principal));
        return ResponseEntity.noContent().build();
    }

    @Data
    public static class CreatePassRequest {
        private String purpose;
        private String visitorName;
        private LocalDateTime validFrom;
        private LocalDateTime validUntil;
        private Integer maxUses;
    }
}
