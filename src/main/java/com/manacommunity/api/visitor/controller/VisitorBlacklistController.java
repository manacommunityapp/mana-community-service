package com.manacommunity.api.visitor.controller;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.visitor.entity.VisitorBlacklist;
import com.manacommunity.api.visitor.repository.VisitorBlacklistRepository;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/visitors/blacklist")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','VISITORS_ADMIN','GUARD','SECURITY','STAFF')")
@RequiredArgsConstructor
public class VisitorBlacklistController {

    private final VisitorBlacklistRepository repo;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<List<VisitorBlacklist>> getBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(repo.findByCommunityIdAndIsActiveTrueOrderByCreatedAtDesc(scopedCommunityId));
    }

    @PostMapping
    public ResponseEntity<VisitorBlacklist> addToBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody BlacklistRequest request) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        VisitorBlacklist entry = repo.save(VisitorBlacklist.builder()
                .communityId(communityId)
                .name(request.getName())
                .phone(request.getPhone())
                .aadhaarLast4(request.getAadhaarLast4())
                .reason(request.getReason())
                .blacklistedByUserId(ErpTenantGuard.requireUserId(principal))
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(entry);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> removeFromBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        repo.findById(id).ifPresent(e -> {
            ErpTenantGuard.requireSameCommunity(principal, e.getCommunityId());
            e.setIsActive(false);
            repo.save(e);
        });
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/check")
    public ResponseEntity<Map<String, Object>> checkBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestBody Map<String, String> body) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        String phone = body.get("phone");
        boolean blacklisted = phone != null && repo.existsByCommunityIdAndPhoneAndIsActiveTrue(scopedCommunityId, phone);
        return ResponseEntity.ok(Map.of("blacklisted", blacklisted, "phone", phone != null ? phone : ""));
    }

    @Data
    public static class BlacklistRequest {
        private String name;
        private String phone;
        private String aadhaarLast4;
        private String reason;
    }
}
