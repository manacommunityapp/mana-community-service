package com.manacommunity.api.access.controller;

import com.manacommunity.api.access.entity.AccessCard;
import com.manacommunity.api.access.service.AccessCardService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/access/cards")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class AccessCardController {

    private final AccessCardService accessCardService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<List<AccessCard>> getCards(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Long userId) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        Long targetUserId = ErpTenantGuard.isCommunityStaff(principal) ? userId : ErpTenantGuard.requireUserId(principal);
        return ResponseEntity.ok(accessCardService.getCards(scopedCommunityId, targetUserId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<AccessCard> issueCard(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody IssueCardRequest request) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        AccessCard card = AccessCard.builder()
                .communityId(communityId)
                .userId(request.getUserId())
                .flatNo(request.getFlatNo())
                .cardNumber(request.getCardNumber())
                .cardType(request.getCardType() != null ? request.getCardType() : "RFID")
                .issuedDate(request.getIssuedDate() != null ? request.getIssuedDate() : LocalDate.now())
                .expiryDate(request.getExpiryDate())
                .build();
        return ResponseEntity.status(HttpStatus.CREATED).body(accessCardService.issueCard(card));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<AccessCard> updateStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        Long expectedCommunityId = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(accessCardService.updateStatus(id, body.get("status"), body.get("reason"), expectedCommunityId));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<Void> deactivateCard(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        Long expectedCommunityId = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        accessCardService.deactivateCard(id, expectedCommunityId);
        return ResponseEntity.noContent().build();
    }

    @Data
    public static class IssueCardRequest {
        private Long userId;
        private String flatNo;
        private String cardNumber;
        private String cardType;
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate issuedDate;
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate expiryDate;
    }
}
