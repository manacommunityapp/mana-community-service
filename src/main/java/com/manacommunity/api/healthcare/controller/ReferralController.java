package com.manacommunity.api.healthcare.controller;

import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.healthcare.entity.Referral;
import com.manacommunity.api.healthcare.service.ReferralService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import com.manacommunity.api.healthcare.security.HealthRecordAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/healthcare/referrals")
@RequiredArgsConstructor
@PreAuthorize(HealthRecordAccess.OFFICE)
public class ReferralController {

    private final ReferralService referralService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<Referral> create(
            @RequestBody Referral referral,
            @AuthenticationPrincipal UserPrincipal principal) {
        referral.setId(null);
        referral.setCommunityId(principal.getCommunityId());
        return ResponseEntity.status(201).body(referralService.create(referral));
    }

    @PutMapping({"/{id}/appointment-booked", "/{id}/accept"})
    public ResponseEntity<Referral> bookAppointment(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSociety(id, principal);
        LocalDate date = (body != null && body.get("appointmentDate") != null)
                ? LocalDate.parse(body.get("appointmentDate"))
                : LocalDate.now();
        return ResponseEntity.ok(referralService.markAppointmentBooked(id, date));
    }

    @PutMapping({"/{id}/outcome", "/{id}/complete"})
    public ResponseEntity<Referral> updateOutcome(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSociety(id, principal);
        String outcomeNotes = body != null ? body.get("outcomeNotes") : null;
        String feedback = body != null ? body.get("feedbackToReferrer") : null;
        String status = body != null ? body.getOrDefault("status", "COMPLETED") : "COMPLETED";
        return ResponseEntity.ok(referralService.updateOutcome(id, outcomeNotes, feedback, status));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping
    public ResponseEntity<List<Referral>> list(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(referralService.getByCommunity(principal.getCommunityId()));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping("/pending")
    public ResponseEntity<List<Referral>> pending(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(referralService.getPendingReferrals(principal.getCommunityId()));
    }

    @PreAuthorize(HealthRecordAccess.PATIENT_CAREGIVER_OR_OFFICE)
    @GetMapping("/patient/{patientUserId}")
    public ResponseEntity<List<Referral>> forPatient(
            @PathVariable Long patientUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(referralService.getByPatient(principal.getCommunityId(), patientUserId));
    }

    private void requireOwnSociety(Long id, UserPrincipal principal) {
        referralService.communityOf(id).ifPresent(owner ->
                AccessRules.requireSociety(loggedInUserService.resolve(principal), owner, "Referral"));
    }
}
