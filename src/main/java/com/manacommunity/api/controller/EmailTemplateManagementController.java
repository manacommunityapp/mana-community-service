package com.manacommunity.api.controller;

import com.manacommunity.api.dto.email.EmailTemplateManagementDtos.*;
import com.manacommunity.api.email.EmailTemplateManagementService;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/email")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('VIEW_COMMS_TEMPLATES') or hasAuthority('EDIT_COMMS_TEMPLATES')")
public class EmailTemplateManagementController {

    private final EmailTemplateManagementService service;

    private static void requireCommunityAccess(UserPrincipal principal, Long communityId) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        boolean isSuperAdmin = principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()) || "SUPER_ADMIN".equals(a.getAuthority()));
        if (isSuperAdmin) {
            return;
        }
        if (communityId == null || !communityId.equals(principal.getCommunityId())) {
            throw new AccessDeniedException("Cross-community email template access is not permitted.");
        }
    }

    @GetMapping("/communities/{communityId}/branding")
    public BrandingResponse getBranding(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireCommunityAccess(principal, communityId);
        return service.getBranding(communityId);
    }

    @PutMapping("/communities/{communityId}/branding")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('EDIT_COMMS_TEMPLATES')")
    public BrandingResponse saveBranding(
            @PathVariable Long communityId,
            @RequestBody BrandingRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return service.saveBranding(communityId, request);
    }

    @GetMapping("/communities/{communityId}/headers")
    public List<HeaderFooterResponse> listHeaders(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireCommunityAccess(principal, communityId);
        return service.listHeaders(communityId);
    }

    @PostMapping("/communities/{communityId}/headers")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('EDIT_COMMS_TEMPLATES')")
    public ResponseEntity<HeaderFooterResponse> createHeader(
            @PathVariable Long communityId,
            @Valid @RequestBody HeaderFooterRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createHeader(communityId, request));
    }

    @PutMapping("/communities/{communityId}/headers/{headerId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('EDIT_COMMS_TEMPLATES')")
    public HeaderFooterResponse updateHeader(
            @PathVariable Long communityId,
            @PathVariable Long headerId,
            @Valid @RequestBody HeaderFooterRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return service.updateHeader(communityId, headerId, request);
    }

    @GetMapping("/communities/{communityId}/footers")
    public List<HeaderFooterResponse> listFooters(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireCommunityAccess(principal, communityId);
        return service.listFooters(communityId);
    }

    @PostMapping("/communities/{communityId}/footers")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('EDIT_COMMS_TEMPLATES')")
    public ResponseEntity<HeaderFooterResponse> createFooter(
            @PathVariable Long communityId,
            @Valid @RequestBody HeaderFooterRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createFooter(communityId, request));
    }

    @PutMapping("/communities/{communityId}/footers/{footerId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('EDIT_COMMS_TEMPLATES')")
    public HeaderFooterResponse updateFooter(
            @PathVariable Long communityId,
            @PathVariable Long footerId,
            @Valid @RequestBody HeaderFooterRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return service.updateFooter(communityId, footerId, request);
    }

    @GetMapping("/communities/{communityId}/templates")
    public List<TemplateSummaryResponse> listTemplates(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireCommunityAccess(principal, communityId);
        return service.listTemplates(communityId);
    }

    @GetMapping("/communities/{communityId}/templates/{templateCode}")
    public TemplateDetailResponse getTemplate(
            @PathVariable Long communityId,
            @PathVariable String templateCode,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return service.getTemplate(communityId, templateCode);
    }

    @PostMapping("/communities/{communityId}/templates")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('EDIT_COMMS_TEMPLATES')")
    public ResponseEntity<TemplateDetailResponse> createTemplate(
            @PathVariable Long communityId,
            @Valid @RequestBody TemplateRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createTemplate(communityId, request));
    }

    @PutMapping("/communities/{communityId}/templates/{templateId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN') or hasAuthority('EDIT_COMMS_TEMPLATES')")
    public TemplateDetailResponse updateTemplate(
            @PathVariable Long communityId,
            @PathVariable Long templateId,
            @Valid @RequestBody TemplateRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        return service.updateTemplate(communityId, templateId, request);
    }

    @PostMapping("/communities/{communityId}/templates/{templateCode}/preview")
    public PreviewResponse previewActiveTemplate(
            @PathVariable Long communityId,
            @PathVariable String templateCode,
            @RequestBody(required = false) PreviewRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        Map<String, Object> data = request == null ? Map.of() : request.data();
        return service.previewActiveTemplate(communityId, templateCode, data);
    }

    @PostMapping("/communities/{communityId}/templates/by-id/{templateId}/preview")
    public PreviewResponse previewTemplate(
            @PathVariable Long communityId,
            @PathVariable Long templateId,
            @RequestBody(required = false) PreviewRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        requireCommunityAccess(principal, communityId);
        Map<String, Object> data = request == null ? Map.of() : request.data();
        return service.previewTemplate(communityId, templateId, data);
    }

    @GetMapping("/dynamic-fields")
    public List<DynamicFieldResponse> listDynamicFields() {
        return service.listDynamicFields();
    }
}
