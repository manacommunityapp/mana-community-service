package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.homeservice.dto.HomeServiceBidRequest;
import com.manacommunity.api.homeservice.dto.HomeServiceRequirementRequest;
import com.manacommunity.api.homeservice.model.entity.HomeServiceRequirementEntity;
import com.manacommunity.api.homeservice.model.entity.RequirementWorkerResponseEntity;
import com.manacommunity.api.homeservice.service.HomeServiceRequirementService;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController("homeServiceRequirementController")
@RequestMapping("/api/v1/home-services/requirements")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HomeServiceRequirementController {
    private final HomeServiceRequirementService requirementService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<HomeServiceRequirementEntity> createRequirement(@RequestBody HomeServiceRequirementRequest req,
                                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(requirementService.createRequirement(req, requireUser(principal)));
    }

    @GetMapping
    public ResponseEntity<List<HomeServiceRequirementEntity>> getRequirements(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        return ResponseEntity.ok(requirementService.getCommunityRequirements(communityId));
    }

    @PostMapping("/{id}/bids")
    public ResponseEntity<RequirementWorkerResponseEntity> submitBid(@PathVariable String id, @RequestBody HomeServiceBidRequest req,
                                                                       @AuthenticationPrincipal UserPrincipal principal) {
        req.setRequestId(id);
        return ResponseEntity.ok(requirementService.submitBid(req, requireUser(principal)));
    }

    @GetMapping("/{id}/bids")
    public ResponseEntity<List<RequirementWorkerResponseEntity>> getBids(@PathVariable String id,
                                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(requirementService.getBidsForRequirement(id, requireUser(principal)));
    }

    private AppUser requireUser(UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return loggedInUserService.resolve(principal);
    }
}
