package com.manacommunity.api.controller;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.dto.admin.*;
import com.manacommunity.api.platform.dpdp.DataRightsRequest;
import com.manacommunity.api.platform.dpdp.DataRightsRequestRepository;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.service.AdminService;
import com.manacommunity.api.user.dto.AdminCreateUserRequest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.AdminUserService;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

/**
 * Admin-only REST controller.
 *
 * All endpoints require the caller to have role ADMIN or SUPER_ADMIN
 * (enforced by @PreAuthorize at the method level so non-admins receive 403).
 *
 * Base path: /api/admin
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final LoggedInUserService loggedInUserService;
    private final AdminService        adminService;

    @Autowired(required = false)
    private AdminUserService adminUserService;

    @Autowired(required = false)
    private DataRightsRequestRepository dataRightsRequestRepository;

    @Autowired(required = false)
    private AppUserRepository appUserRepository;

    /**
     * POST /api/admin/members/bulk-upload
     * Transactional batch resident + flat + membership onboarding without static default passwords.
     */
    @PostMapping("/members/bulk-upload")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Map<String, Object>> bulkUploadMembers(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        if (adminUserService == null) {
            throw new IllegalStateException("AdminUserService is required for bulk upload.");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> records = body != null && body.get("records") instanceof List<?> rawList
                ? (List<Map<String, Object>>) rawList
                : List.of();
        int validRows = 0;
        int invalidRows = 0;
        List<Map<String, Object>> errors = new ArrayList<>();
        com.manacommunity.api.user.model.AppUser uploader = loggedInUserService.resolve(principal);

        for (int i = 0; i < records.size(); i++) {
            Map<String, Object> row = records.get(i);
            try {
                String fullName = Objects.toString(row.get("fullName"), "").trim();
                String[] parts = fullName.split("\\s+", 2);
                String firstName = parts.length > 0 && !parts[0].isBlank() ? parts[0] : "Resident";
                String lastName = parts.length > 1 ? parts[1] : "Member";

                AdminCreateUserRequest req = new AdminCreateUserRequest();
                req.setFirstName(firstName);
                req.setLastName(lastName);
                req.setEmail(Objects.toString(row.get("email"), "").trim());
                req.setPhone(Objects.toString(row.get("phone"), "").trim());
                req.setTower(Objects.toString(row.get("tower"), "MAIN").trim());
                req.setFlatNo(Objects.toString(row.get("flatNumber"), "").trim());
                req.setOccupancyStatus(Objects.toString(row.get("occupancyStatus"), "OWNER").trim());
                req.setRole(Objects.toString(row.get("role"), "RESIDENT").trim());
                req.setCommunityId(communityId);
                req.setIsActive(true);
                AccessRules.requireMayGrant(uploader, List.of(req.getRole()));
                adminUserService.createUser(req);
                validRows++;
            } catch (Exception ex) {
                invalidRows++;
                errors.add(Map.of(
                        "row", i + 1,
                        "email", Objects.toString(row.get("email"), ""),
                        "error", ex.getMessage() != null ? ex.getMessage() : "Invalid row"));
            }
        }

        Map<String, Object> job = new LinkedHashMap<>();
        job.put("id", "BULK-" + System.currentTimeMillis());
        job.put("filename", Objects.toString(body != null ? body.get("filename") : null, "bulk-onboarding.csv"));
        job.put("totalRows", records.size());
        job.put("validRows", validRows);
        job.put("invalidRows", invalidRows);
        job.put("status", invalidRows == records.size() && !records.isEmpty() ? "FAILED" : "COMPLETED");
        job.put("dispatchedInvites", validRows);
        job.put("uploadedAt", Instant.now().toString());
        job.put("errors", errors);
        return ResponseEntity.ok(job);
    }

    // ── Helper ────────────────────────────────────────────────────────

    private AppUser resolveAdmin(UserPrincipal principal) {
        return loggedInUserService.resolve(principal);
    }

    // ── Dashboard stats ───────────────────────────────────────────────

    /**
     * GET /api/admin/stats
     * Returns headline counters for the admin dashboard.
     */
    @GetMapping("/stats")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN', 'MODERATOR')")
    public ResponseEntity<AdminStatsResponse> getStats(
            @AuthenticationPrincipal UserPrincipal principal) {

        AppUser admin = resolveAdmin(principal);
        return ResponseEntity.ok(adminService.getStats(admin));
    }

    // ── Member management ─────────────────────────────────────────────

    /**
     * GET /api/admin/members?status=PENDING|ACTIVE|SUSPENDED|ALL&search=&page=0&size=20
     */
    @GetMapping("/members")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN', 'MODERATOR')")
    public ResponseEntity<PagedAdminResponse<AdminMemberResponse>> getMembers(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "ALL")  String status,
            @RequestParam(required = false)       String search,
            @RequestParam(defaultValue = "0")    int    page,
            @RequestParam(defaultValue = "20")   int    size) {

        AppUser admin = resolveAdmin(principal);
        return ResponseEntity.ok(adminService.getMembers(admin, status, search, page, size));
    }

    /**
     * PUT /api/admin/members/{id}/approve
     * Sets kycStatus=VERIFIED, isActive=true.
     */
    @PutMapping("/members/{id}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Void> approveMember(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        adminService.approveMember(resolveAdmin(principal), id);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT /api/admin/members/{id}/reject
     * Sets kycStatus=REJECTED, isActive=false.
     * Optional body: { "reason": "..." }
     */
    @PutMapping("/members/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Void> rejectMember(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) MemberActionRequest body) {

        String reason = body != null ? body.getReason() : null;
        adminService.rejectMember(resolveAdmin(principal), id, reason);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT /api/admin/members/{id}/suspend
     * Sets isActive=false. Cannot suspend another ADMIN.
     * Optional body: { "reason": "..." }
     */
    @PutMapping("/members/{id}/suspend")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Void> suspendMember(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) MemberActionRequest body) {

        String reason = body != null ? body.getReason() : null;
        adminService.suspendMember(resolveAdmin(principal), id, reason);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT /api/admin/members/{id}/activate
     * Sets isActive=true, kycStatus=VERIFIED.
     */
    @PutMapping("/members/{id}/activate")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Void> activateMember(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        adminService.activateMember(resolveAdmin(principal), id);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT /api/admin/members/{id}/role
     * Body: { "role": "ADMIN" }
     */
    @PutMapping("/members/{id}/role")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Void> changeMemberRole(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {

        String role = body.getOrDefault("role", "").trim();
        if (role.isBlank()) return ResponseEntity.badRequest().build();
        adminService.changeMemberRole(resolveAdmin(principal), id, role);
        return ResponseEntity.ok().build();
    }

    // ── Content Moderation ────────────────────────────────────────────

    /**
     * GET /api/admin/reports?status=PENDING|RESOLVED|DISMISSED|ALL&page=0&size=20
     */
    @GetMapping("/reports")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN', 'MODERATOR')")
    public ResponseEntity<PagedAdminResponse<ReportResponse>> getReports(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "PENDING") String status,
            @RequestParam(defaultValue = "0")       int    page,
            @RequestParam(defaultValue = "20")      int    size) {

        AppUser admin = resolveAdmin(principal);
        return ResponseEntity.ok(adminService.getReports(admin, status, page, size));
    }

    /**
     * DELETE /api/admin/content/{type}/{id}
     * type: post | comment
     */
    @DeleteMapping("/content/{type}/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN', 'MODERATOR')")
    public ResponseEntity<Void> removeContent(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String type,
            @PathVariable Long   id) {

        adminService.removeContent(resolveAdmin(principal), type, id);
        return ResponseEntity.noContent().build();
    }

    /**
     * PUT /api/admin/reports/{id}/resolve
     */
    @PutMapping("/reports/{id}/resolve")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN', 'MODERATOR')")
    public ResponseEntity<Void> resolveReport(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        adminService.resolveReport(resolveAdmin(principal), id);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT /api/admin/reports/{id}/dismiss
     */
    @PutMapping("/reports/{id}/dismiss")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN', 'MODERATOR')")
    public ResponseEntity<Void> dismissReport(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        adminService.dismissReport(resolveAdmin(principal), id);
        return ResponseEntity.ok().build();
    }

    // ── Announcements ─────────────────────────────────────────────────

    /**
     * GET /api/admin/announcements?page=0&size=20
     */
    @GetMapping("/announcements")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN', 'MODERATOR')")
    public ResponseEntity<PagedAdminResponse<AnnouncementResponse>> getAnnouncements(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {

        AppUser admin = resolveAdmin(principal);
        return ResponseEntity.ok(adminService.getAnnouncements(admin, page, size));
    }

    /**
     * POST /api/admin/announcements
     * Body: CreateAnnouncementRequest
     */
    @PostMapping("/announcements")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<AnnouncementResponse> createAnnouncement(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateAnnouncementRequest request) {

        AppUser admin = resolveAdmin(principal);
        AnnouncementResponse created = adminService.createAnnouncement(admin, request);
        return ResponseEntity.status(201).body(created);
    }

    /**
     * PUT /api/admin/announcements/{id}/pin
     * Body: { "pinned": true | false }
     */
    @PutMapping("/announcements/{id}/pin")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<AnnouncementResponse> pinAnnouncement(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, Boolean> body) {

        boolean pinned = Boolean.TRUE.equals(body.get("pinned"));
        AppUser admin = resolveAdmin(principal);
        return ResponseEntity.ok(adminService.pinAnnouncement(admin, id, pinned));
    }

    /**
     * DELETE /api/admin/announcements/{id}
     */
    @DeleteMapping("/announcements/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Void> deleteAnnouncement(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        adminService.deleteAnnouncement(resolveAdmin(principal), id);
        return ResponseEntity.noContent().build();
    }

    // ── Community Settings ────────────────────────────────────────────

    /**
     * GET /api/admin/community/settings
     */
    @GetMapping("/community/settings")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<CommunitySettingsResponse> getCommunitySettings(
            @AuthenticationPrincipal UserPrincipal principal) {

        return ResponseEntity.ok(adminService.getCommunitySettings(resolveAdmin(principal)));
    }

    /**
     * PUT /api/admin/community/settings
     * Partial update — only non-null fields are applied.
     */
    @PutMapping("/community/settings")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<CommunitySettingsResponse> updateCommunitySettings(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody UpdateCommunitySettingsRequest request) {

        AppUser admin = resolveAdmin(principal);
        return ResponseEntity.ok(adminService.updateCommunitySettings(admin, request));
    }

    /**
     * POST /api/admin/community/regenerate-invite
     * Rotates the community's invite code. Old links stop working immediately.
     * Returns: { "inviteCode": "NEWCODE" }
     */
    @PostMapping("/community/regenerate-invite")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Map<String, String>> regenerateInviteCode(
            @AuthenticationPrincipal UserPrincipal principal) {

        return ResponseEntity.ok(adminService.regenerateInviteCode(resolveAdmin(principal)));
    }

    // ── Privacy / GDPR / DPDP data requests ──────────────────────────────────

    @GetMapping("/privacy/requests")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> getPrivacyRequests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        if (dataRightsRequestRepository == null) {
            return ResponseEntity.ok(List.of());
        }
        Page<DataRightsRequest> requestPage = privacyRequestsPage(communityId, status, page, size);
        return ResponseEntity.ok(mapPrivacyRequests(requestPage, communityId).getContent());
    }

    /** Paged variant for admin clients that need total counts and page navigation. */
    @GetMapping("/privacy/requests/paged")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<PagedAdminResponse<Map<String, Object>>> getPagedPrivacyRequests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        Page<DataRightsRequest> requestPage = dataRightsRequestRepository == null
                ? Page.empty(PageRequest.of(Math.max(page, 0), Math.max(1, Math.min(size, 100))))
                : privacyRequestsPage(communityId, status, page, size);
        return ResponseEntity.ok(PagedAdminResponse.from(mapPrivacyRequests(requestPage, communityId), row -> row));
    }

    private Page<DataRightsRequest> privacyRequestsPage(Long communityId, String status, int page, int size) {
        String normalized = status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)
                ? ("PENDING_APPROVAL".equalsIgnoreCase(status) ? "PENDING" : status.trim().toUpperCase(Locale.ROOT))
                : null;
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.max(1, Math.min(size, 100)));
        return dataRightsRequestRepository.findAdminPage(communityId, normalized, pageable);
    }

    private Page<Map<String, Object>> mapPrivacyRequests(Page<DataRightsRequest> requests, Long communityId) {
        List<Long> residentIds = requests.getContent().stream()
                .map(DataRightsRequest::getResidentId).filter(Objects::nonNull).distinct().toList();
        Map<Long, AppUserRepository.CommunityMemberSummary> users = residentIds.isEmpty() || appUserRepository == null
                ? Map.of()
                : appUserRepository.findCommunityMemberSummariesByCommunityIdAndIdIn(communityId, residentIds).stream()
                        .collect(java.util.stream.Collectors.toMap(AppUserRepository.CommunityMemberSummary::getId,
                                user -> user));
        return requests.map(request -> toPrivacyRequestMap(request, users.get(request.getResidentId())));
    }

    @PostMapping("/privacy/requests/{requestId}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Map<String, Object>> approvePrivacyRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long requestId,
            @RequestBody(required = false) Map<String, Object> body) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        DataRightsRequest req = requireCommunityPrivacyRequest(requestId, communityId);
        req.setStatus("COMPLETED");
        req.setResolvedAt(Instant.now());
        req.setResolvedBy(ErpTenantGuard.requireUserId(principal));
        if (body != null && body.get("notes") != null) {
            req.setResolutionNotes(body.get("notes").toString());
        }
        req = dataRightsRequestRepository.save(req);
        return ResponseEntity.ok(toPrivacyRequestMap(req, findPrivacyResident(communityId, req.getResidentId())));
    }

    @PostMapping("/privacy/requests/{requestId}/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Map<String, Object>> rejectPrivacyRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long requestId,
            @RequestBody(required = false) Map<String, Object> body) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        DataRightsRequest req = requireCommunityPrivacyRequest(requestId, communityId);
        req.setStatus("REJECTED");
        req.setResolvedAt(Instant.now());
        req.setResolvedBy(ErpTenantGuard.requireUserId(principal));
        req.setResolutionNotes(body != null && body.get("reason") != null
                ? body.get("reason").toString() : "Rejected by community admin");
        req = dataRightsRequestRepository.save(req);
        return ResponseEntity.ok(toPrivacyRequestMap(req, findPrivacyResident(communityId, req.getResidentId())));
    }

    private DataRightsRequest requireCommunityPrivacyRequest(Long requestId, Long communityId) {
        if (dataRightsRequestRepository == null) {
            throw new IllegalStateException("DataRightsRequestRepository not available");
        }
        DataRightsRequest req = dataRightsRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Privacy request not found: " + requestId));
        if (!communityId.equals(req.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community privacy request access denied.");
        }
        return req;
    }

    private Map<String, Object> toPrivacyRequestMap(
            DataRightsRequest req, AppUserRepository.CommunityMemberSummary user) {
        String mappedStatus = "PENDING".equalsIgnoreCase(req.getStatus()) ? "PENDING_APPROVAL" : req.getStatus();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", String.valueOf(req.getId()));
        map.put("userId", req.getResidentId() != null ? req.getResidentId() : 0L);
        map.put("userName", user != null && user.getFullName() != null ? user.getFullName() : "Resident");
        map.put("userEmail", user != null && user.getEmail() != null ? user.getEmail() : "");
        map.put("userFlat", user != null && user.getFlatNo() != null ? user.getFlatNo() : "");
        map.put("requestType", req.getRequestType() != null ? req.getRequestType() : "DATA_EXPORT_PORTABILITY");
        map.put("framework", "DPDP_ACT_2023");
        map.put("status", mappedStatus);
        map.put("requestedAt", req.getRequestedAt() != null ? req.getRequestedAt().toString() : Instant.now().toString());
        map.put("dueBy", (req.getRequestedAt() != null ? req.getRequestedAt() : Instant.now()).plusSeconds(30L * 86400).toString());
        map.put("reason", req.getReason());
        map.put("dualAdminSignoffs", req.getResolvedBy() != null ? List.of(String.valueOf(req.getResolvedBy())) : List.of());
        map.put("completedAt", req.getResolvedAt() != null ? req.getResolvedAt().toString() : null);
        return map;
    }

    private AppUserRepository.CommunityMemberSummary findPrivacyResident(Long communityId, Long residentId) {
        if (appUserRepository == null || residentId == null) return null;
        return appUserRepository.findCommunityMemberSummariesByCommunityIdAndIdIn(communityId, List.of(residentId))
                .stream().findFirst().orElse(null);
    }
}
