package com.manacommunity.api.platform.dpdp;

import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/data-rights")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class DataRightsController {

    private final DataRightsRequestRepository repo;

    // Resident submits a data rights request
    @PostMapping("/request")
    public ResponseEntity<ApiResponse<DataRightsRequest>> submitRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, String> body) {
        DataRightsRequest req = new DataRightsRequest();
        req.setResidentId(ErpTenantGuard.requireUserId(principal));
        req.setCommunityId(ErpTenantGuard.requireCommunityId(principal));
        req.setRequestType(body.get("requestType"));
        req.setReason(body.get("reason"));
        req.setStatus("PENDING");
        req.setRequestedAt(Instant.now());
        req.setCreatedAt(Instant.now());
        return ResponseEntity.ok(ApiResponse.ok(repo.save(req)));
    }

    // Resident views their own requests
    @GetMapping("/my-requests")
    public ResponseEntity<ApiResponse<List<DataRightsRequest>>> myRequests(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(repo.findByResidentId(ErpTenantGuard.requireUserId(principal))));
    }

    // Admin reviews requests for their community
    @GetMapping("/community/{communityId}")
    @PreAuthorize("hasAnyAuthority('Admin','Manage Privacy','View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','SECRETARY','PRESIDENT')")
    public ResponseEntity<ApiResponse<List<DataRightsRequest>>> communityRequests(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long communityId,
            @RequestParam(defaultValue = "PENDING") String status) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(ApiResponse.ok(repo.findByCommunityIdAndStatus(scopedCommunityId, status)));
    }

    // Admin resolves a request
    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAnyAuthority('Admin','Manage Privacy','View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','SECRETARY','PRESIDENT')")
    public ResponseEntity<ApiResponse<DataRightsRequest>> resolve(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, String> body) {
        Long actorId = ErpTenantGuard.requireUserId(principal);
        return repo.findById(id).map(req -> {
            ErpTenantGuard.requireSameCommunity(principal, req.getCommunityId());
            req.setStatus(body.getOrDefault("status", "COMPLETED"));
            req.setResolutionNotes(body.get("notes"));
            req.setResolvedAt(Instant.now());
            req.setResolvedBy(actorId);
            return ResponseEntity.<ApiResponse<DataRightsRequest>>ok(ApiResponse.ok(repo.save(req)));
        }).orElse(ResponseEntity.notFound().<ApiResponse<DataRightsRequest>>build());
    }
}
