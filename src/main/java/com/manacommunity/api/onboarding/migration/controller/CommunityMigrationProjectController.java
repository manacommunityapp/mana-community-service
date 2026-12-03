package com.manacommunity.api.onboarding.migration.controller;

import com.manacommunity.api.onboarding.migration.model.MigrationProjectDtos.*;
import com.manacommunity.api.onboarding.migration.service.CommunityMigrationProjectService;
import com.manacommunity.api.onboarding.migration.service.CommunityMigrationImportService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class CommunityMigrationProjectController {
    private final CommunityMigrationProjectService migrationService;
    private final CommunityMigrationImportService importService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/api/admin/communities/{communityId}/migration-projects")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<ProjectView> create(
            @PathVariable Long communityId,
            @Valid @RequestBody CreateRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        ProjectView created = migrationService.create(communityId, request, actor.getId(), scopedCommunity(actor));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/api/admin/communities/{communityId}/migration-projects")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public List<ProjectView> list(@PathVariable Long communityId,
                                  @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return migrationService.list(communityId, scopedCommunity(actor));
    }

    @GetMapping("/api/admin/migration-projects/{projectId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ProjectView get(@PathVariable Long projectId,
                           @AuthenticationPrincipal UserPrincipal principal) {
        return migrationService.get(projectId, scopedCommunity(loggedInUserService.resolve(principal)));
    }

    @PatchMapping("/api/admin/migration-projects/{projectId}/milestones/{code}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ProjectView updateMilestone(@PathVariable Long projectId,
                                       @PathVariable String code,
                                       @Valid @RequestBody UpdateMilestoneRequest request,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return migrationService.updateMilestone(projectId, code, request, actor.getId(), scopedCommunity(actor));
    }

    @PostMapping("/api/admin/migration-projects/{projectId}/reconciliations")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<ReconciliationView> recordReconciliation(@PathVariable Long projectId,
                                                                    @Valid @RequestBody ReconciliationRequest request,
                                                                    @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(migrationService.recordReconciliation(
                projectId, request, actor.getId(), scopedCommunity(actor)));
    }

    @PostMapping("/api/admin/migration-projects/{projectId}/reconciliations/{reconciliationId}/approve")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ReconciliationView approveReconciliation(@PathVariable Long projectId,
                                                     @PathVariable Long reconciliationId,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return migrationService.approveReconciliation(projectId, reconciliationId, actor.getId(), scopedCommunity(actor));
    }

    @PostMapping(value = "/api/admin/migration-projects/{projectId}/imports", consumes = "multipart/form-data")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<ImportBatchView> stageImport(@PathVariable Long projectId,
                                                       @RequestParam String moduleKey,
                                                       @RequestPart("file") MultipartFile file,
                                                       @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(importService.stage(
                projectId, moduleKey, file, actor.getId(), scopedCommunity(actor)));
    }

    @GetMapping("/api/admin/migration-projects/{projectId}/imports")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public List<ImportBatchView> listImports(@PathVariable Long projectId,
                                             @AuthenticationPrincipal UserPrincipal principal) {
        return importService.list(projectId, scopedCommunity(loggedInUserService.resolve(principal)));
    }

    @GetMapping("/api/admin/migration-projects/{projectId}/cutover-readiness")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ReadinessView cutoverReadiness(@PathVariable Long projectId,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        return migrationService.readiness(projectId, scopedCommunity(loggedInUserService.resolve(principal)));
    }

    @PostMapping("/api/admin/migration-projects/{projectId}/cutover")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public ProjectView startCutover(@PathVariable Long projectId,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return migrationService.startCutover(projectId, actor.getId(), scopedCommunity(actor));
    }

    private static Long scopedCommunity(AppUser actor) {
        if (actor.hasRole("SUPER_ADMIN")) return null;
        if (actor.getCommunity() == null) throw new AccessDeniedException("Community context is required");
        return actor.getCommunity().getId();
    }
}
