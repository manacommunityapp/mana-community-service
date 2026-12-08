package com.manacommunity.api.adtech.controller;

import com.manacommunity.api.adtech.dto.AdTechDtos.*;
import com.manacommunity.api.adtech.service.AdServingService;
import com.manacommunity.api.adtech.service.AdTechCampaignManagementService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/adtech")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class AdTechController {

    private final AdServingService adServingService;
    private final AdTechCampaignManagementService managementService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/ad-request")
    public ResponseEntity<AdResponseDto> requestAd(@RequestBody AdRequestDto request) {
        return adServingService.selectAd(request)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/impression")
    public ResponseEntity<Void> fireImpression(@RequestBody ImpressionEventDto event) {
        adServingService.recordImpression(event);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/click")
    public ResponseEntity<Void> fireClick(@RequestBody ClickEventDto event) {
        adServingService.recordClick(event);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/campaigns")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<List<AdCampaignDto>> listCampaigns(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String city) {
        return ResponseEntity.ok(adServingService.listCampaigns(status, city));
    }

    @GetMapping("/campaigns/{campaignId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<AdCampaignDto> getCampaign(@PathVariable String campaignId) {
        return ResponseEntity.ok(adServingService.getCampaign(campaignId));
    }

    @GetMapping("/campaigns/{campaignId}/budget")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<BudgetPacingStateDto> getBudgetState(@PathVariable String campaignId) {
        return ResponseEntity.ok(adServingService.getBudgetState(campaignId));
    }

    @PostMapping("/campaigns/{campaignId}/pause")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<Void> pauseCampaign(@PathVariable String campaignId) {
        adServingService.pauseCampaign(campaignId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/campaigns/{campaignId}/resume")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<Void> resumeCampaign(@PathVariable String campaignId) {
        adServingService.resumeCampaign(campaignId);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/placements")
    public ResponseEntity<List<AdPlacementDto>> listPlacements() {
        return ResponseEntity.ok(managementService.listPlacements());
    }

    @PostMapping("/campaigns")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<AdCampaignDto> createCampaign(
            @RequestBody CreateCampaignRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(managementService.createCampaign(request, principal != null ? principal.getUserId() : null));
    }

    @PostMapping("/campaigns/{campaignId}/submit")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<Void> submitCampaign(
            @PathVariable String campaignId,
            @AuthenticationPrincipal UserPrincipal principal) {
        managementService.submitCampaign(campaignId, principal != null ? principal.getUserId() : null);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/campaigns/{campaignId}/approve")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<Void> approveCampaign(
            @PathVariable String campaignId,
            @AuthenticationPrincipal UserPrincipal principal) {
        managementService.approveCampaign(campaignId, principal != null ? principal.getUserId() : null);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/campaigns/{campaignId}/return-for-changes")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<Void> returnCampaignForChanges(
            @PathVariable String campaignId,
            @RequestBody ReturnForChangesRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        managementService.returnForChanges(
                campaignId,
                request != null ? request.reason() : null,
                principal != null ? principal.getUserId() : null);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/campaigns/{campaignId}/report")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<CampaignReportDto> getCampaignReport(@PathVariable String campaignId) {
        return ResponseEntity.ok(managementService.getCampaignReport(campaignId));
    }

    @GetMapping("/campaigns/{campaignId}/audit")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<List<CampaignAuditEntryDto>> getCampaignAudit(@PathVariable String campaignId) {
        return ResponseEntity.ok(managementService.getCampaignAudit(campaignId));
    }

    @GetMapping("/advertisers")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<List<AdvertiserDto>> listAdvertisers() {
        return ResponseEntity.ok(managementService.listAdvertisers());
    }

    @PostMapping("/advertisers")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<AdvertiserDto> createAdvertiser(@RequestBody CreateAdvertiserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(managementService.createAdvertiser(request));
    }

    @PatchMapping("/advertisers/{advertiserId}/status")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<AdvertiserDto> updateAdvertiserStatus(
            @PathVariable String advertiserId,
            @RequestBody AdvertiserStatusUpdateRequest request) {
        return ResponseEntity.ok(managementService.updateAdvertiserStatus(
                advertiserId,
                request != null ? request.status() : null,
                request != null ? request.notes() : null));
    }

    @GetMapping("/inventory/participations")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<List<CommunityInventoryDto>> listCommunityInventory(
            @RequestParam(required = false) String placementId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scoped = ErpTenantGuard.isSuperAdmin(principal)
                ? null
                : ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(managementService.listCommunityInventory(placementId, scoped));
    }

    @PostMapping("/inventory/community/request")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<CommunityInventoryDto> requestCommunityPlacement(
            @RequestBody CommunityInventoryRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(managementService.requestCommunityPlacement(communityId, request));
    }

    @PatchMapping("/inventory/communities/{communityId}/{placementId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<CommunityInventoryDto> decideCommunityPlacement(
            @PathVariable Long communityId,
            @PathVariable String placementId,
            @RequestBody CommunityInventoryDecisionRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(managementService.decideCommunityPlacement(scopedId, placementId, request));
    }

    @GetMapping("/campaigns/{campaignId}/leads")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<List<CampaignLeadDto>> listCampaignLeads(@PathVariable String campaignId) {
        return ResponseEntity.ok(managementService.listCampaignLeads(campaignId));
    }

    @PostMapping("/campaigns/{campaignId}/lead")
    public ResponseEntity<CampaignLeadDto> submitLead(
            @PathVariable String campaignId,
            @RequestBody SubmitLeadRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser resident = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(managementService.submitLead(campaignId, resident, request));
    }

    @PatchMapping("/leads/{leadId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<CampaignLeadDto> updateLeadStatus(
            @PathVariable String leadId,
            @RequestBody UpdateLeadStatusRequest request) {
        return ResponseEntity.ok(managementService.updateLeadStatus(
                leadId, request != null ? request.status() : null));
    }

    @GetMapping("/campaigns/{campaignId}/activations")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<List<CampaignActivationDto>> listActivations(@PathVariable String campaignId) {
        return ResponseEntity.ok(managementService.listActivations(campaignId));
    }

    @PostMapping("/campaigns/{campaignId}/activations")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<CampaignActivationDto> createActivation(
            @PathVariable String campaignId,
            @RequestBody CreateActivationRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(managementService.createActivation(
                        campaignId, request, principal != null ? principal.getUserId() : null));
    }

    @PatchMapping("/activations/{activationId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','MARKETPLACE_ADMIN')")
    public ResponseEntity<CampaignActivationDto> updateActivation(
            @PathVariable String activationId,
            @RequestBody UpdateActivationRequest request) {
        return ResponseEntity.ok(managementService.updateActivation(activationId, request));
    }
}
