package com.manacommunity.api.healthcare.service;

import com.manacommunity.api.healthcare.entity.ProviderCredential;
import com.manacommunity.api.healthcare.repository.ProviderCredentialRepository;
import lombok.RequiredArgsConstructor;
import com.manacommunity.api.security.AccessRules;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProviderCredentialService {

    private final ProviderCredentialRepository repo;

    @Transactional
    public ProviderCredential addCredential(ProviderCredential cred) {
        return repo.save(cred);
    }

    @Transactional
    public ProviderCredential verify(Long id, Long verifiedBy) {
        ProviderCredential cred = repo.findById(id)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("ProviderCredential", id));
        AccessRules.requireCallersSociety(cred.getCommunityId(), "ProviderCredential");
        cred.setVerified(true);
        cred.setVerifiedBy(verifiedBy);
        cred.setVerifiedAt(Instant.now());
        cred.setUpdatedAt(Instant.now());
        return repo.save(cred);
    }

    public List<ProviderCredential> getByProvider(Long communityId, Long providerId) {
        return repo.findByCommunityIdAndProviderId(communityId, providerId);
    }

    public List<ProviderCredential> getByCommunity(Long communityId) {
        return repo.findByCommunityIdOrderByExpiryDateAsc(communityId);
    }

    public List<ProviderCredential> getExpiring(Long communityId, int days) {
        LocalDate cutoff = LocalDate.now().plusDays(Math.max(0, days));
        return repo.findByCommunityIdOrderByExpiryDateAsc(communityId).stream()
                .filter(c -> c.getExpiryDate() != null && !c.getExpiryDate().isAfter(cutoff))
                .toList();
    }

    @Transactional
    public ProviderCredential updateCredential(Long id, Long communityId, ProviderCredential patch) {
        ProviderCredential cred = repo.findById(id)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("ProviderCredential", id));
        if (communityId != null && cred.getCommunityId() != null && !communityId.equals(cred.getCommunityId())) {
            throw new com.manacommunity.api.exception.UnauthorizedActionException("Credential belongs to another community");
        }
        if (patch.getCredentialType() != null) cred.setCredentialType(patch.getCredentialType());
        if (patch.getCredentialNumber() != null) cred.setCredentialNumber(patch.getCredentialNumber());
        if (patch.getIssuedBy() != null) cred.setIssuedBy(patch.getIssuedBy());
        if (patch.getIssuedDate() != null) cred.setIssuedDate(patch.getIssuedDate());
        if (patch.getExpiryDate() != null) cred.setExpiryDate(patch.getExpiryDate());
        if (patch.getDocumentUrl() != null) cred.setDocumentUrl(patch.getDocumentUrl());
        cred.setUpdatedAt(Instant.now());
        return repo.save(cred);
    }

    /** Runs daily at 8am — marks alert flags on expiring credentials. */
    @Scheduled(cron = "0 0 8 * * *")
    @Transactional
    public void checkExpiringCredentials() {
        LocalDate today = LocalDate.now();

        List<ProviderCredential> expiring30 = repo.findExpiringSoon30(today.plusDays(30));
        for (ProviderCredential c : expiring30) {
            log.info("Credential expiry 30-day alert: provider={} type={} expiry={}", c.getProviderId(), c.getCredentialType(), c.getExpiryDate());
            c.setAlertSent30(true);
            repo.save(c);
        }

        List<ProviderCredential> expiring7 = repo.findExpiringSoon7(today.plusDays(7));
        for (ProviderCredential c : expiring7) {
            log.info("Credential expiry 7-day alert: provider={} type={} expiry={}", c.getProviderId(), c.getCredentialType(), c.getExpiryDate());
            c.setAlertSent7(true);
            repo.save(c);
        }
    }
}
