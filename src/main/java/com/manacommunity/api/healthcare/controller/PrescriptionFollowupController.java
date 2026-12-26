package com.manacommunity.api.healthcare.controller;

import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.healthcare.entity.PrescriptionFollowup;
import com.manacommunity.api.healthcare.service.PrescriptionFollowupService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import com.manacommunity.api.healthcare.security.HealthRecordAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/healthcare/followups")
@RequiredArgsConstructor
@PreAuthorize(HealthRecordAccess.OFFICE)
public class PrescriptionFollowupController {

    private final PrescriptionFollowupService followupService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<PrescriptionFollowup> create(
            @RequestBody PrescriptionFollowup followup,
            @AuthenticationPrincipal UserPrincipal principal) {
        followup.setId(null);
        followup.setCommunityId(principal.getCommunityId());
        return ResponseEntity.status(201).body(followupService.create(followup));
    }

    /** The patient may tick off their own follow-up. */
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/{id}/complete")
    public ResponseEntity<PrescriptionFollowup> complete(@PathVariable Long id,
                                                         @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(followupService.markComplete(id));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping({"", "/pending"})
    public ResponseEntity<List<PrescriptionFollowup>> pending(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String date,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = principal != null ? principal.getCommunityId() : null;
        if (communityId != null && !communityId.equals(cid)) {
            AccessRules.requireSociety(loggedInUserService.resolve(principal), communityId, "Society");
            cid = communityId;
        }
        return ResponseEntity.ok(followupService.getPendingForCommunity(cid));
    }

    @PreAuthorize(HealthRecordAccess.PATIENT_CAREGIVER_OR_OFFICE)
    @GetMapping("/patient/{patientUserId}")
    public ResponseEntity<List<PrescriptionFollowup>> forPatient(
            @PathVariable Long patientUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(followupService.getForPatient(principal.getCommunityId(), patientUserId));
    }
}
