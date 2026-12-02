package com.manacommunity.api.academy.controller;

import com.manacommunity.api.academy.service.AcademyService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/academy")
@RequiredArgsConstructor
public class AcademyController {

    private static final String ADMIN_ROLE = "hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')";

    private final AcademyService academyService;

    @GetMapping("/categories")
    public ResponseEntity<List<Map<String, Object>>> getCategories(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal != null ? principal.getCommunityId() : null;
        return ResponseEntity.ok(academyService.getCategories(communityId));
    }

    @GetMapping("/programs")
    public ResponseEntity<List<Map<String, Object>>> getPrograms(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String learningType,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Long communityId = requireCommunity(principal);
        return ResponseEntity.ok(academyService.getPrograms(
                communityId, principal.getId(), category, status, learningType, q, page, size));
    }

    @GetMapping("/programs/search")
    public ResponseEntity<List<Map<String, Object>>> searchPrograms(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Long communityId = requireCommunity(principal);
        return ResponseEntity.ok(academyService.getPrograms(
                communityId, principal.getId(), null, null, null, q, page, size));
    }

    @PostMapping("/programs")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> createProgram(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(academyService.createProgram(principal, request, true));
    }

    @GetMapping("/programs/{id}")
    public ResponseEntity<Map<String, Object>> getProgram(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.getProgram(id, requireCommunity(principal), principal.getId()));
    }

    @PutMapping("/programs/{id}")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> updateProgram(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> request) {
        return ResponseEntity.ok(academyService.updateProgram(id, requireCommunity(principal), principal.getId(), request));
    }

    @DeleteMapping("/programs/{id}")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Void> deleteProgram(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        academyService.deleteProgram(id, requireCommunity(principal));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/checkout-options")
    public ResponseEntity<Map<String, Object>> checkoutOptions(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.getCheckoutOptions(requireCommunity(principal)));
    }

    @PostMapping("/programs/{programId}/payment-order")
    public ResponseEntity<Map<String, Object>> createPaymentOrder(
            @PathVariable Long programId,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) Map<String, String> body) {
        String provider = body != null ? body.get("gatewayProvider") : null;
        return ResponseEntity.ok(academyService.createProgramPaymentOrder(programId, principal, provider));
    }

    @PostMapping("/programs/{programId}/enroll")
    public ResponseEntity<Map<String, Object>> enroll(
            @PathVariable Long programId,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(academyService.enroll(programId, principal, body != null ? body : Map.of()));
    }

    @DeleteMapping("/programs/{programId}/enroll")
    public ResponseEntity<Void> cancelEnrollment(
            @PathVariable Long programId,
            @AuthenticationPrincipal UserPrincipal principal) {
        academyService.cancelEnrollment(programId, principal.getId(), requireCommunity(principal));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/my-enrollments")
    public ResponseEntity<List<Map<String, Object>>> myEnrollments(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        requireCommunity(principal);
        return ResponseEntity.ok(academyService.myEnrollments(principal.getId(), page, size));
    }

    @GetMapping("/programs/{programId}/roster")
    public ResponseEntity<List<Map<String, Object>>> programRoster(
            @PathVariable Long programId,
            @RequestParam(required = false) Long sessionId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.getProgramRoster(programId, principal, sessionId));
    }

    // ── Certificates ─────────────────────────────────────────────────────────

    @GetMapping("/certificates")
    public ResponseEntity<List<Map<String, Object>>> getCertificates(@AuthenticationPrincipal UserPrincipal principal) {
        requireCommunity(principal);
        return ResponseEntity.ok(academyService.getMyCertificates(principal.getId()));
    }

    @GetMapping("/certificates/{certId}")
    public ResponseEntity<Map<String, Object>> getCertificate(
            @PathVariable Long certId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.getCertificate(certId, requireCommunity(principal)));
    }

    @GetMapping("/certificates/verify/{hashOrNumber}")
    public ResponseEntity<Map<String, Object>> verifyCertificate(@PathVariable String hashOrNumber) {
        return ResponseEntity.ok(academyService.verifyCertificate(hashOrNumber));
    }

    @PostMapping("/programs/{programId}/certificates/issue")
    public ResponseEntity<List<Map<String, Object>>> issueCertificates(
            @PathVariable Long programId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.issueProgramCertificates(programId, principal));
    }

    // ── Attendance ───────────────────────────────────────────────────────────

    @GetMapping("/enrollments/{enrollmentId}/qr-token")
    public ResponseEntity<Map<String, Object>> enrollmentQrToken(
            @PathVariable Long enrollmentId,
            @RequestParam(required = false) Long sessionId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.issueEnrollmentQrToken(enrollmentId, principal, sessionId));
    }

    @PostMapping("/attendance/check-in")
    public ResponseEntity<Map<String, Object>> checkIn(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.ok(academyService.checkInByToken(principal, body));
    }

    @PostMapping("/sessions/{sessionId}/attendance")
    public ResponseEntity<Map<String, Object>> markSessionAttendance(
            @PathVariable Long sessionId,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.ok(academyService.markSessionAttendance(sessionId, principal, body != null ? body : Map.of()));
    }

    @PostMapping("/teaching/attendees/{enrollmentId}/toggle-attendance")
    public ResponseEntity<Map<String, Object>> toggleAttendance(
            @PathVariable Long enrollmentId,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long sessionId = body != null && body.get("sessionId") != null
                ? Long.valueOf(body.get("sessionId").toString())
                : null;
        return ResponseEntity.ok(academyService.toggleAttendeeAttendance(enrollmentId, principal, sessionId));
    }

    // ── Reviews ──────────────────────────────────────────────────────────────

    @GetMapping("/programs/{programId}/reviews")
    public ResponseEntity<List<Map<String, Object>>> getReviews(
            @PathVariable Long programId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.getProgramReviews(programId, requireCommunity(principal)));
    }

    @PostMapping("/programs/{programId}/reviews")
    public ResponseEntity<Map<String, Object>> submitReview(
            @PathVariable Long programId,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(academyService.submitReview(programId, principal, body));
    }

    // ── Instructors & Teaching ───────────────────────────────────────────────

    @GetMapping("/instructors")
    public ResponseEntity<List<Map<String, Object>>> getInstructors(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(academyService.getInstructors(requireCommunity(principal), status));
    }

    @GetMapping("/instructors/me")
    public ResponseEntity<Map<String, Object>> myInstructorProfile(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.getInstructorByUserId(requireCommunity(principal), principal.getId()));
    }

    @GetMapping("/instructors/user/{userId}")
    public ResponseEntity<Map<String, Object>> instructorByUserId(
            @PathVariable Long userId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.getInstructorByUserId(requireCommunity(principal), userId));
    }

    @PostMapping("/instructors/apply")
    public ResponseEntity<Map<String, Object>> applyAsInstructor(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(academyService.applyAsInstructor(principal, body));
    }

    @GetMapping("/teaching/dashboard")
    public ResponseEntity<Map<String, Object>> teachingDashboard(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.teachingDashboard(principal));
    }

    @PostMapping("/teaching/workshops")
    public ResponseEntity<Map<String, Object>> createWorkshop(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(academyService.createProgram(principal, request, false));
    }

    // ── Admin Governance ─────────────────────────────────────────────────────

    @GetMapping("/admin/stats")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> adminStats(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.adminStats(requireCommunity(principal)));
    }

    @GetMapping("/admin/instructors/pending")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<List<Map<String, Object>>> pendingInstructors(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.pendingInstructors(requireCommunity(principal)));
    }

    @PostMapping("/admin/instructors/{id}/approve")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> approveInstructor(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.updateInstructorStatus(id, principal, "APPROVED", null));
    }

    @PostMapping("/admin/instructors/{id}/reject")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> rejectInstructor(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        String reason = body != null ? body.get("reason") : null;
        return ResponseEntity.ok(academyService.updateInstructorStatus(id, principal, "REJECTED", reason));
    }

    @GetMapping("/admin/instructors/{id}/history")
    public ResponseEntity<List<Map<String, Object>>> instructorHistory(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.instructorHistory(id, principal));
    }

    @GetMapping("/admin/programs/pending")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<List<Map<String, Object>>> pendingPrograms(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.pendingPrograms(requireCommunity(principal), principal.getId()));
    }

    @PostMapping("/admin/programs/{id}/approve")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> approveProgram(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.approveOrRejectProgram(id, requireCommunity(principal), true));
    }

    @PostMapping("/admin/programs/{id}/reject")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> rejectProgram(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(academyService.approveOrRejectProgram(id, requireCommunity(principal), false));
    }

    private static Long requireCommunity(UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required");
        }
        if (principal.getCommunityId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community context is required");
        }
        return principal.getCommunityId();
    }
}
