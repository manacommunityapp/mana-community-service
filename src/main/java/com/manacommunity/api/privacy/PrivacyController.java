package com.manacommunity.api.privacy;

import com.manacommunity.api.healthcare.service.CaregiverConsentService;
import com.manacommunity.api.email.EmailMessage;
import com.manacommunity.api.email.EmailService;
import com.manacommunity.api.privacy.dto.DataDeletionRequestDto;
import com.manacommunity.api.privacy.dto.DataRetentionPolicyDto;
import com.manacommunity.api.privacy.dto.UserDataExportDto;
import com.manacommunity.api.privacy.dto.UserPrivacySettingsDto;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping({"/api/privacy", "/privacy", "/api/api/privacy", "/api/v1/privacy"})
@RequiredArgsConstructor
public class PrivacyController {

    private final UserPrivacySettingsService privacySettingsService;
    private final DataDeletionService dataDeletionService;
    private final UserDataExportService dataExportService;
    private final DataRetentionService retentionService;
    private final LoggedInUserService loggedInUserService;
    private final ConsentRecordRepository consentRepo;
    private final DataRightsRequestRepository rightsRepo;
    private final EmailService emailService;
    private final DataRightsRateLimiter rateLimiter;
    private final PrivacyNoticeMetadata noticeMetadata;
    private final CaregiverConsentService caregiverConsentService;
    private final HealthAccessLogService healthAccessLogService;

    /** Configured in production only after the grievance mailbox is monitored and verified. */
    @Value("${app.privacy.dpo-email:}")
    private String dpoEmail;

    // ── Privacy Settings ───────────────────────────────────────────────────

    @GetMapping("/settings")
    public ResponseEntity<UserPrivacySettingsDto> getMyPrivacySettings(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(privacySettingsService.getSettings(user.getId()));
    }

    @PutMapping("/settings")
    public ResponseEntity<UserPrivacySettingsDto> updateMyPrivacySettings(
            @Valid @RequestBody UserPrivacySettingsDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(privacySettingsService.updateSettings(user.getId(), dto));
    }

    // ── Consents (persisted) ────────────────────────────────────────────────

    @GetMapping("/notice")
    public ResponseEntity<Map<String, Object>> getPrivacyNoticeMetadata() {
        return ResponseEntity.ok(noticeMetadata.publicMetadata());
    }

    private static final List<Map<String, Object>> CONSENT_CATALOG = List.of(
        Map.of("id", "ESSENTIAL",          "type", "ESSENTIAL",          "title", "Essential Society Operations",      "required", true,  "description", "Gate access, visitor verification, and emergency alerts. Required for platform use."),
        Map.of("id", "PUSH_NOTIFICATIONS", "type", "PUSH_NOTIFICATIONS", "title", "Push & SMS Notifications",          "required", false, "description", "Receive event reminders, payment alerts, and visitor notifications via app push or SMS."),
        Map.of("id", "MARKETING",          "type", "MARKETING",          "title", "Community Offers & Promotions",     "required", false, "description", "Deals and group-buying discounts tailored for society members."),
        Map.of("id", "ANALYTICS",          "type", "ANALYTICS",          "title", "Usage Analytics & Performance",     "required", false, "description", "Anonymous in-app telemetry to improve speed and stability. No data leaves our servers."),
        Map.of("id", "THIRD_PARTY_SHARING","type", "THIRD_PARTY_SHARING","title", "Partner Home Services",             "required", false, "description", "Share your contact with verified plumbing/electrical vendors when you raise a booking."),
        Map.of("id", "BIOMETRIC",          "type", "BIOMETRIC",          "title", "Biometric Gate Access",             "required", false, "description", "Enrol fingerprint/face for touchless turnstile access. Biometric template is hashed; raw image is not retained."),
        Map.of("id", "HEALTH_RECORDS",     "type", "HEALTH_RECORDS",     "title", "Health Records",                    "required", false, "description", "Store and process your prescriptions, lab results, appointments and medical history."),
        Map.of("id", "CAREGIVER_ACCESS",   "type", "CAREGIVER_ACCESS",   "title", "Caregiver Access",                  "required", false, "description", "Let the caregivers you name see your health records. Withdrawing this removes every caregiver's access.")
    );

    @GetMapping("/consents")
    public ResponseEntity<List<Map<String, Object>>> getMyConsents(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<ConsentRecord> latest = consentRepo.findLatestPerPurposeForUser(user.getId());
        Map<String, Boolean> stateMap = latest.stream()
                .collect(Collectors.toMap(ConsentRecord::getConsentPurpose, ConsentRecord::getGranted));

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> catalog : CONSENT_CATALOG) {
            String id = (String) catalog.get("id");
            boolean defaultGranted = "ESSENTIAL".equals(id);
            boolean granted = stateMap.getOrDefault(id, defaultGranted);
            Map<String, Object> row = new LinkedHashMap<>(catalog);
            row.put("granted", granted);
            row.put("updatedAt", stateMap.containsKey(id)
                    ? latest.stream().filter(c -> id.equals(c.getConsentPurpose()))
                            .max(Comparator.comparing(ConsentRecord::getCreatedAt))
                            .map(c -> c.getCreatedAt().toString()).orElse(null)
                    : null);
            result.add(row);
        }
        return ResponseEntity.ok(result);
    }

    @PostMapping("/consents")
    public ResponseEntity<?> updateConsent(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal,
            HttpServletRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        String purpose = Objects.toString(body.get("purpose"), "").trim().toUpperCase(Locale.ROOT);
        Object grantedValue = body.get("granted");
        if (!(grantedValue instanceof Boolean) && !List.of("true", "false").contains(Objects.toString(grantedValue, "").toLowerCase(Locale.ROOT))) {
            return ResponseEntity.badRequest().body(Map.of("error", "granted must be a boolean"));
        }
        boolean granted = Boolean.parseBoolean(Objects.toString(grantedValue, "false"));

        if (!isSupportedConsentPurpose(purpose)) {
            return ResponseEntity.badRequest().body(Map.of("error", "purpose must be one of: " + supportedConsentPurposes()));
        }
        if ("ESSENTIAL".equals(purpose) && !granted) {
            return ResponseEntity.badRequest().body(Map.of("error", "Essential consent cannot be revoked"));
        }
        if (!granted) endWhatTheConsentAllowed(user, purpose);
        Optional<ConsentRecord> current = consentRepo.findFirstByUserIdAndConsentPurposeOrderByCreatedAtDesc(user.getId(), purpose);
        if (current.isPresent() && Boolean.valueOf(granted).equals(current.get().getGranted())) {
            return ResponseEntity.ok(Map.of("status", "SUCCESS", "purpose", purpose, "granted", granted, "unchanged", true));
        }

        ConsentRecord record = ConsentRecord.builder()
                .userId(user.getId())
                .consentPurpose(purpose)
                .granted(granted)
                .sourceIp(extractIp(request))
                .collectionPoint((String) body.getOrDefault("collectionPoint", "SETTINGS"))
                .noticeVersion(noticeMetadata.getVersion())
                .build();
        consentRepo.save(record);

        if (!granted) sendConsentWithdrawalAcknowledgement(user, purpose);

        return ResponseEntity.ok(Map.of("status", "SUCCESS", "purpose", purpose, "granted", granted));
    }

    @DeleteMapping("/consents/{purpose}")
    public ResponseEntity<?> revokeConsent(
            @PathVariable String purpose,
            @AuthenticationPrincipal UserPrincipal principal,
            HttpServletRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        String normalizedPurpose = purpose == null ? "" : purpose.trim().toUpperCase(Locale.ROOT);
        if (!isSupportedConsentPurpose(normalizedPurpose)) {
            return ResponseEntity.badRequest().body(Map.of("error", "purpose must be one of: " + supportedConsentPurposes()));
        }
        if ("ESSENTIAL".equals(normalizedPurpose)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Essential consent cannot be revoked"));
        }
        endWhatTheConsentAllowed(user, normalizedPurpose);
        Optional<ConsentRecord> current = consentRepo.findFirstByUserIdAndConsentPurposeOrderByCreatedAtDesc(user.getId(), normalizedPurpose);
        if (current.isPresent() && Boolean.FALSE.equals(current.get().getGranted())) {
            return ResponseEntity.ok(Map.of("status", "SUCCESS", "purpose", normalizedPurpose, "granted", false, "alreadyRevoked", true));
        }
        ConsentRecord record = ConsentRecord.builder()
                .userId(user.getId())
                .consentPurpose(normalizedPurpose)
                .granted(false)
                .sourceIp(extractIp(request))
                .collectionPoint("SETTINGS")
                .noticeVersion(noticeMetadata.getVersion())
                .build();
        consentRepo.save(record);
        sendConsentWithdrawalAcknowledgement(user, normalizedPurpose);
        return ResponseEntity.ok(Map.of("status", "SUCCESS", "purpose", normalizedPurpose, "granted", false));
    }

    // ── Data Portability / View My Data ────────────────────────────────────

    @GetMapping("/my-data")
    public ResponseEntity<UserDataExportDto> getMyData(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dataExportService.exportUserData(user.getId()));
    }

    // ── Anonymization & Audit Log ──────────────────────────────────────────

    @PostMapping("/anonymize")
    public ResponseEntity<?> requestAnonymization(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        DataDeletionRequestDto request = dataDeletionService.submitRequest(user.getId(), "User requested anonymization", communityId);
        return ResponseEntity.accepted().body(Map.of("status", "REQUESTED", "requestId", request.getId(), "message", "Anonymization request submitted for review."));
    }

    @GetMapping("/audit-log")
    public ResponseEntity<?> getAuditLog(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<ConsentRecord> records = consentRepo.findByUserId(user.getId());
        List<Map<String, Object>> logs = records.stream()
                .map(r -> Map.<String, Object>of(
                        "id", r.getId(),
                        "action", r.getGranted() ? "CONSENT_GRANTED" : "CONSENT_REVOKED",
                        "purpose", r.getConsentPurpose(),
                        "actor", user.getEmail(),
                        "timestamp", r.getCreatedAt().toString(),
                        "collectionPoint", r.getCollectionPoint() != null ? r.getCollectionPoint() : "",
                        "noticeVersion", r.getNoticeVersion() != null ? r.getNoticeVersion() : ""
                ))
                .collect(Collectors.toList());
        return ResponseEntity.ok(logs);
    }

    // ── Data-Rights Requests (DPDP s.12–13) ──────────────────────────────

    /** Who opened the caller's health records, newest first. */
    @GetMapping("/health-access-log")
    public ResponseEntity<List<HealthAccessLogService.Entry>> getHealthAccessLog(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(healthAccessLogService.forPatient(principal.getUserId()));
    }

    /** Contact is published only after real officer and organization details are configured. */
    @GetMapping("/grievance-contact")
    public ResponseEntity<?> grievanceContact() {
        if (!noticeMetadata.hasCompleteGrievanceContact()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "status", "CONTACT_NOT_CONFIGURED",
                    "message", "Grievance contact publication is pending verified organization and officer details."
            ));
        }
        return ResponseEntity.ok(Map.of(
            "grievanceOfficer", noticeMetadata.getOfficerName(),
            "organisation", noticeMetadata.getOrganizationName(),
            "email", noticeMetadata.getOfficerEmail(),
            "address", noticeMetadata.getOfficerAddress(),
            "noticeVersion", noticeMetadata.getVersion(),
            "reviewStatus", "DRAFT_PENDING_LEGAL_REVIEW"
        ));
    }

    @PostMapping("/data-rights")
    public ResponseEntity<?> submitDataRightsRequest(
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        // DPDP — rate-limit to prevent bulk/automated rights requests.
        rateLimiter.checkAndRecord(user.getId());

        String rightType = Objects.toString(body.get("rightType"), "").toUpperCase();
        String description = body.get("description");

        if (rightType.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "rightType is required"));
        }
        List<String> validTypes = List.of("ACCESS", "CORRECTION", "ERASURE", "PORTABILITY", "GRIEVANCE", "NOMINATION");
        if (!validTypes.contains(rightType)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid rightType. Must be one of: " + validTypes));
        }

        DataRightsRequest req = DataRightsRequest.builder()
                .userId(user.getId())
                .communityId(user.getCommunity() != null ? user.getCommunity().getId() : null)
                .userEmail(user.getEmail())
                .rightType(rightType)
                .description(description)
                .correctionDetails(body.get("correctionDetails"))
                .build();
        DataRightsRequest saved = rightsRepo.save(req);

        // Send an acknowledgement; its wording and legal timing remain subject to review.
        sendDataRightsAcknowledgement(user, saved);
        // Notify the configured officer mailbox; the target date is operational, not legal advice.
        sendDpoDataRightsNotification(user, saved);

        return ResponseEntity.ok(Map.of(
                "id", saved.getId(),
                "status", saved.getStatus(),
                "rightType", saved.getRightType(),
                "dueBy", saved.getDueBy().toString(),
                "message", "Request submitted for review. Applicable response timelines remain subject to legal review."
        ));
    }

    @GetMapping("/data-rights")
    public ResponseEntity<?> getMyDataRightsRequests(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(rightsRepo.findByUserIdOrderByCreatedAtDesc(user.getId()));
    }

    @GetMapping("/admin/data-rights")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<?> getAdminDataRightsRequests(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser admin = loggedInUserService.resolve(principal);
        if ("SUPER_ADMIN".equalsIgnoreCase(admin.getRole())) return ResponseEntity.ok(rightsRepo.findByStatusOrderByCreatedAtAsc("PENDING"));
        Long communityId = admin.getCommunity() != null ? admin.getCommunity().getId() : null;
        if (communityId == null) throw new org.springframework.security.access.AccessDeniedException("Community context is required.");
        return ResponseEntity.ok(rightsRepo.findByCommunityIdAndStatusOrderByCreatedAtAsc(communityId, "PENDING"));
    }

    @PostMapping("/admin/data-rights/{id}/process")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<?> processDataRightsRequest(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser admin = loggedInUserService.resolve(principal);
        DataRightsRequest req = rightsRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Request not found: " + id));
        if (!"SUPER_ADMIN".equalsIgnoreCase(admin.getRole())) {
            Long communityId = admin.getCommunity() != null ? admin.getCommunity().getId() : null;
            if (communityId == null || !communityId.equals(req.getCommunityId())) throw new org.springframework.security.access.AccessDeniedException("Request is outside the administrator community.");
        }
        String nextStatus = Objects.toString(body.get("status"), "COMPLETED").toUpperCase();
        if (!List.of("ACKNOWLEDGED", "IN_PROGRESS", "COMPLETED", "REJECTED").contains(nextStatus)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid data-rights request status."));
        }
        req.setStatus(nextStatus);
        req.setAdminNotes(body.get("notes"));
        req.setProcessedBy(admin.getId());
        DataRightsRequest updated = rightsRepo.save(req);
        sendDataRightsStatusNotification(updated);
        return ResponseEntity.ok(updated);
    }

    // Optional so narrow tests can build the controller without them.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.privacy.HealthDataAccessLogRepository healthAccessLog;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.user.repository.AppUserRepository users;

    /**
     * Who has read the caller's health records: doctors and staff whose reads were logged
     * under {@code @HealthDataAccess}. Newest first, at most 200.
     */
    @GetMapping("/health-access-log")
    public ResponseEntity<List<Map<String, Object>>> getMyHealthAccessLog(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (healthAccessLog == null) return ResponseEntity.ok(List.of());
        var entries = healthAccessLog.findBySubjectUserIdOrderByAccessedAtDesc(user.getId()).stream().limit(200).toList();
        Map<Long, String> names = new HashMap<>();
        if (users != null) {
            users.findAllById(entries.stream().map(e -> e.getAccessorId()).filter(Objects::nonNull).distinct().toList())
                    .forEach(u -> names.put(u.getId(), u.getFullName()));
        }
        List<Map<String, Object>> out = entries.stream().map(e -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", e.getId());
            row.put("accessorType", user.getId().equals(e.getAccessorId()) ? "YOU" : e.getAccessorType());
            row.put("accessorName", names.get(e.getAccessorId()));
            row.put("byPatient", user.getId().equals(e.getAccessorId())); // the app shows "You" for these
            row.put("accessType", "VIEW");
            row.put("recordType", e.getRecordType());
            row.put("purpose", e.getAccessPurpose());
            row.put("accessedAt", e.getAccessedAt() != null ? e.getAccessedAt().toString() : null);
            return row;
        }).toList();
        return ResponseEntity.ok(out);
    }

    // ── Data Deletion Requests ─────────────────────────────────────────────

    @PostMapping("/deletion-request")
    public ResponseEntity<DataDeletionRequestDto> requestAccountDeletion(
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String reason = (body != null) ? body.get("reason") : null;
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(dataDeletionService.submitRequest(user.getId(), reason, communityId));
    }

    @GetMapping("/deletion-request/status")
    public ResponseEntity<List<DataDeletionRequestDto>> getMyDeletionRequests(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dataDeletionService.getUserRequests(user.getId()));
    }

    @PostMapping("/deletion-request/cancel")
    public ResponseEntity<DataDeletionRequestDto> cancelAccountDeletion(
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long requestId = null;
        if (body != null && body.containsKey("requestId") && body.get("requestId") != null) {
            requestId = Long.valueOf(body.get("requestId").toString());
        }
        return ResponseEntity.ok(dataDeletionService.cancelRequest(requestId, user.getId()));
    }

    @GetMapping("/admin/deletion-requests")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<List<DataDeletionRequestDto>> getAdminDeletionRequests(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if ("SUPER_ADMIN".equalsIgnoreCase(user.getRole())) return ResponseEntity.ok(dataDeletionService.getAllPendingRequests());
        if (communityId == null) throw new org.springframework.security.access.AccessDeniedException("Community context is required.");
        return ResponseEntity.ok(dataDeletionService.getCommunityRequests(communityId));
    }

    @PostMapping("/admin/deletion-requests/{id}/process")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<DataDeletionRequestDto> processDeletionRequest(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String notes = (body != null) ? body.get("notes") : null;
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(dataDeletionService.processDeletion(id, user.getId(), notes, communityId, "SUPER_ADMIN".equalsIgnoreCase(user.getRole())));
    }

    @PostMapping("/admin/deletion-requests/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<DataDeletionRequestDto> rejectDeletionRequest(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String notes = (body != null) ? body.get("notes") : null;
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(dataDeletionService.rejectRequest(id, user.getId(), notes, communityId, "SUPER_ADMIN".equalsIgnoreCase(user.getRole())));
    }

    // ── Retention Policies ─────────────────────────────────────────────────

    @GetMapping("/admin/retention-policies")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<List<DataRetentionPolicyDto>> getRetentionPolicies(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(retentionService.getPolicies(communityId));
    }

    @PutMapping("/admin/retention-policies/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<DataRetentionPolicyDto> updateRetentionPolicy(
            @PathVariable Long id,
            @RequestBody DataRetentionPolicyDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser admin = loggedInUserService.resolve(principal);
        Long communityId = admin.getCommunity() != null ? admin.getCommunity().getId() : null;
        return ResponseEntity.ok(retentionService.updatePolicy(id, dto, communityId, "SUPER_ADMIN".equalsIgnoreCase(admin.getRole())));
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private String extractIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * DPDP Act 2023 s.13 — acknowledge the data principal's rights request.
     * Sends an acknowledgement; legal timing and wording remain subject to review.
     */
    private void sendDataRightsAcknowledgement(AppUser user, DataRightsRequest req) {
        String subject = "Your data rights request has been received — Ref #" + req.getId();
        String html = "<div style='font-family:sans-serif;max-width:600px;'>"
            + "<h2 style='color:#4f46e5;'>Data Rights Request Acknowledged</h2>"
            + "<p>Dear " + escapeHtml(user.getFullName()) + ",</p>"
            + "<p>We have received your <strong>" + req.getRightType() + "</strong> request (Reference #" + req.getId() + ") "
            + "submitted under the <strong>Digital Personal Data Protection (DPDP) Act 2023</strong>.</p>"
            + "<table style='width:100%;border-collapse:collapse;margin:16px 0;'>"
            + "<tr><td style='padding:8px;background:#f8fafc;font-weight:600;width:40%;'>Request Type</td>"
            + "<td style='padding:8px;'>" + req.getRightType() + "</td></tr>"
            + "<tr><td style='padding:8px;background:#f8fafc;font-weight:600;'>Reference #</td>"
            + "<td style='padding:8px;'>" + req.getId() + "</td></tr>"
            + "<tr><td style='padding:8px;background:#f8fafc;font-weight:600;'>Submitted</td>"
            + "<td style='padding:8px;'>" + req.getCreatedAt().toLocalDate() + "</td></tr>"
            + "<tr><td style='padding:8px;background:#f8fafc;font-weight:600;'>Target review date</td>"
            + "<td style='padding:8px;'><strong>" + req.getDueBy().toLocalDate() + "</strong></td></tr>"
            + "</table>"
            + "<p>We will review your request and contact you with an update. Applicable response timelines are subject to legal review.</p>"
            + (noticeMetadata.hasCompleteGrievanceContact() ? "<p>For questions, contact "
                + escapeHtml(noticeMetadata.getOfficerName()) + " at <a href='mailto:" + escapeHtml(noticeMetadata.getOfficerEmail()) + "'>"
                + escapeHtml(noticeMetadata.getOfficerEmail()) + "</a>.</p>" : "")
            + "<p style='color:#64748b;font-size:12px;margin-top:24px;'>"
            + "This is an automated acknowledgement from Mana Community Privacy Centre. "
            + "Please do not reply to this email. [LEGAL REVIEW REQUIRED: verify this notice meets DPDP s.13]</p>"
            + "</div>";
        emailService.send(new EmailMessage(user.getEmail(), user.getFullName(), subject, html));
    }

    /**
     * Notifies the configured officer inbox when a new privacy request is submitted.
     */
    private void sendDpoDataRightsNotification(AppUser user, DataRightsRequest req) {
        if (dpoEmail == null || dpoEmail.isBlank()) return;
        String subject = "[ACTION REQUIRED] New DPDP Rights Request #" + req.getId()
                + " — " + req.getRightType() + " — Due " + req.getDueBy().toLocalDate();
        String html = "<div style='font-family:sans-serif;max-width:600px;'>"
            + "<h2 style='color:#dc2626;'>New Data Rights Request — Action Required</h2>"
            + "<p>A person has submitted a privacy rights request for review. The applicable response timeline is subject to legal review.</p>"
            + "<table style='width:100%;border-collapse:collapse;margin:16px 0;'>"
            + "<tr><td style='padding:8px;background:#fef2f2;font-weight:600;width:40%;'>Reference #</td>"
            + "<td style='padding:8px;'>" + req.getId() + "</td></tr>"
            + "<tr><td style='padding:8px;background:#fef2f2;font-weight:600;'>Right Type</td>"
            + "<td style='padding:8px;'><strong>" + req.getRightType() + "</strong></td></tr>"
            + "<tr><td style='padding:8px;background:#fef2f2;font-weight:600;'>Data Principal</td>"
            + "<td style='padding:8px;'>" + user.getFullName() + " &lt;" + user.getEmail() + "&gt;</td></tr>"
            + "<tr><td style='padding:8px;background:#fef2f2;font-weight:600;'>Submitted</td>"
            + "<td style='padding:8px;'>" + req.getCreatedAt().toLocalDate() + "</td></tr>"
            + "<tr><td style='padding:8px;background:#fef2f2;font-weight:600;'>Target review date</td>"
            + "<td style='padding:8px;'><strong style='color:#dc2626;'>" + req.getDueBy().toLocalDate() + "</strong></td></tr>"
            + (req.getDescription() != null ? "<tr><td style='padding:8px;background:#fef2f2;font-weight:600;'>Details</td>"
            + "<td style='padding:8px;'>" + escapeHtml(req.getDescription()) + "</td></tr>" : "")
            + "</table>"
            + "<p>Process via the admin panel: <em>Privacy &gt; Data Rights Requests</em> (API: POST /api/privacy/admin/data-rights/" + req.getId() + "/process).</p>"
            + "<p style='color:#64748b;font-size:12px;'>This notification was generated automatically by Mana Community. [LEGAL REVIEW REQUIRED]</p>"
            + "</div>";
        emailService.send(new EmailMessage(dpoEmail, "Grievance Officer", subject, html));
    }

    private void sendConsentWithdrawalAcknowledgement(AppUser user, String purpose) {
        if (user.getEmail() == null || user.getEmail().isBlank()) return;
        String html = "<div style='font-family:sans-serif;max-width:600px;'>"
                + "<h2>Consent preference updated</h2>"
                + "<p>Dear " + escapeHtml(user.getFullName()) + ",</p>"
                + "<p>Your consent for <strong>" + escapeHtml(purpose) + "</strong> has been withdrawn.</p>"
                + "<p>We have recorded this change. Processing that relies on this optional consent should stop; other legal or service requirements are handled separately.</p>"
                + "<p>Privacy notice version: " + escapeHtml(noticeMetadata.getVersion()) + "</p>"
                + "</div>";
        emailService.send(new EmailMessage(user.getEmail(), user.getFullName(), "Consent withdrawal recorded", html));
    }

    private void sendDataRightsStatusNotification(DataRightsRequest req) {
        if (req.getUserEmail() == null || req.getUserEmail().isBlank()) return;
        String html = "<div style='font-family:sans-serif;max-width:600px;'>"
                + "<h2>Privacy request status updated</h2>"
                + "<p>Your privacy request (reference #" + req.getId() + ") is now <strong>"
                + escapeHtml(req.getStatus()) + "</strong>.</p>"
                + (req.getAdminNotes() == null || req.getAdminNotes().isBlank() ? ""
                    : "<p>Update: " + escapeHtml(req.getAdminNotes()) + "</p>")
                + "</div>";
        emailService.send(new EmailMessage(req.getUserEmail(), null,
                "Privacy request status updated — Ref #" + req.getId(), html));
    }

    private void endWhatTheConsentAllowed(AppUser user, String purpose) {
        if (CaregiverConsentService.CAREGIVER_ACCESS.equals(purpose)) {
            caregiverConsentService.revokeAllForPatient(user.getId());
        }
    }

    private static boolean isSupportedConsentPurpose(String purpose) {
        return supportedConsentPurposes().contains(purpose);
    }

    private static List<String> supportedConsentPurposes() {
        return CONSENT_CATALOG.stream().map(c -> (String) c.get("id")).toList();
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
