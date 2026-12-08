package com.manacommunity.api.healthcare.controller;

import com.manacommunity.api.healthcare.entity.ProviderCredential;
import com.manacommunity.api.healthcare.service.ProviderCredentialService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/healthcare/credentials")
@RequiredArgsConstructor
public class ProviderCredentialController {

    private final ProviderCredentialService credentialService;

    @PostMapping
    public ResponseEntity<ProviderCredential> add(
            @RequestBody ProviderCredential cred,
            @AuthenticationPrincipal UserPrincipal principal) {
        cred.setCommunityId(principal.getCommunityId());
        return ResponseEntity.status(201).body(credentialService.addCredential(cred));
    }

    @PutMapping("/{id}/verify")
    public ResponseEntity<ProviderCredential> verify(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(credentialService.verify(id, principal.getUserId()));
    }

    @GetMapping
    public ResponseEntity<List<ProviderCredential>> list(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(credentialService.getByCommunity(principal.getCommunityId()));
    }

    @GetMapping("/provider/{providerId}")
    public ResponseEntity<List<ProviderCredential>> byProvider(
            @PathVariable Long providerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(credentialService.getByProvider(principal.getCommunityId(), providerId));
    }

    @GetMapping("/expiring")
    public ResponseEntity<List<ProviderCredential>> expiring(
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "30") int days,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedCid = (principal != null && principal.getCommunityId() != null)
                ? principal.getCommunityId()
                : communityId;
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
