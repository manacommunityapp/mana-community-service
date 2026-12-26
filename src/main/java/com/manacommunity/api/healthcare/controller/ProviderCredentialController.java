package com.manacommunity.api.healthcare.controller;

import com.manacommunity.api.healthcare.entity.ProviderCredential;
import com.manacommunity.api.healthcare.service.ProviderCredentialService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import com.manacommunity.api.healthcare.security.HealthRecordAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/healthcare/credentials")
@RequiredArgsConstructor
@PreAuthorize(HealthRecordAccess.OFFICE)
public class ProviderCredentialController {

    private final ProviderCredentialService credentialService;

    @PostMapping
    public ResponseEntity<ProviderCredential> add(
            @RequestBody ProviderCredential cred,
            @AuthenticationPrincipal UserPrincipal principal) {
        // A new credential always starts unverified, whatever the request says.
        cred.setId(null);
        cred.setVerified(false);
        cred.setVerifiedBy(null);
        cred.setVerifiedAt(null);
        cred.setCommunityId(principal.getCommunityId());
        return ResponseEntity.status(201).body(credentialService.addCredential(cred));
    }

    @PutMapping("/{id}/verify")
    public ResponseEntity<ProviderCredential> verify(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(credentialService.verify(id, principal.getUserId()));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping
    public ResponseEntity<List<ProviderCredential>> list(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(credentialService.getByCommunity(principal.getCommunityId()));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping("/provider/{providerId}")
    public ResponseEntity<List<ProviderCredential>> byProvider(
            @PathVariable Long providerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(credentialService.getByProvider(principal.getCommunityId(), providerId));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping("/expiring")
    public ResponseEntity<List<ProviderCredential>> expiring(
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "30") int days,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedCid = HealthRecordAccess.societyFor(principal, communityId);
        return ResponseEntity.ok(credentialService.getExpiring(scopedCid, days));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ProviderCredential> update(
            @PathVariable Long id,
            @RequestBody ProviderCredential patch,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = principal != null ? principal.getCommunityId() : null;
        return ResponseEntity.ok(credentialService.updateCredential(id, cid, patch));
    }
}
