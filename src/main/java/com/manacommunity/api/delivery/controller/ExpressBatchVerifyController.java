package com.manacommunity.api.delivery.controller;

import com.manacommunity.api.delivery.dto.ShipmentDtos.BatchVerifyRequest;
import com.manacommunity.api.delivery.dto.ShipmentDtos.BatchVerifyResponse;
import com.manacommunity.api.delivery.service.ShipmentDispatchService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operations Parcel Desk gate verification endpoint for seller dispatch batches and express manifests.
 */
@RestController
@RequestMapping("/api/v1/express-delivery/batches")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Tag(name = "Express & Batch Gate Verification", description = "Verify vendor dispatch batch manifests (EXP-B-...) at community gates")
public class ExpressBatchVerifyController {

    private final ShipmentDispatchService service;

    @PostMapping("/verify")
    @PreAuthorize("hasAnyRole('GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    @Operation(summary = "Verify a seller dispatch batch manifest or express delivery batch at the gate")
    public ResponseEntity<BatchVerifyResponse> verifyBatchManifest(
            @RequestBody BatchVerifyRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        String actor = (principal.getUser() != null && principal.getUser().getFullName() != null)
                ? principal.getUser().getFullName()
                : principal.getUsername();
        return ResponseEntity.ok(service.verifyBatchManifestForOps(
                request, cid, ErpTenantGuard.requireUserId(principal), actor));
    }
}
