package com.manacommunity.api.healthcare.service;

import java.util.stream.Collectors;
import java.util.Map;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.privacy.PrivacyNoticeMetadata;
import com.manacommunity.api.privacy.ConsentRecordRepository;
import com.manacommunity.api.privacy.ConsentRecord;
import com.manacommunity.api.exception.ManaCommunityException;
import com.manacommunity.api.healthcare.entity.CaregiverConsent;
import com.manacommunity.api.healthcare.repository.CaregiverConsentRepository;
import com.manacommunity.platform.privacy.HealthDataAccess;
import com.manacommunity.platform.privacy.HealthDataIsolationGuard;
import lombok.RequiredArgsConstructor;
import com.manacommunity.api.healthcare.security.HealthRecordAccess;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CaregiverConsentService {

    /** The purpose the Privacy Centre shows for this. */
    public static final String CAREGIVER_ACCESS = "CAREGIVER_ACCESS";

    private final CaregiverConsentRepository repo;
    private final AppUserRepository users;
    private final CommunityMembershipService memberships;
    private final ConsentRecordRepository consentRecords;
    private final PrivacyNoticeMetadata notice;

    /** Replaces any consent the caregiver already has, so that revoking what is listed takes all of it away. */
    @Transactional
    public CaregiverConsent grantConsent(CaregiverConsent consent) {
        if (consent.getConsentScope() == null || consent.getConsentScope().isBlank()) {
            throw new ManaCommunityException("Choose what the caregiver may do", HttpStatus.BAD_REQUEST, "CONSENT_SCOPE_REQUIRED");
        }
        requireNamedMember(consent);
        if (consent.getValidFrom() == null) {
            consent.setValidFrom(LocalDate.now());
        }
        repo.findByCommunityIdAndPatientUserIdAndCaregiverUserIdAndRevokedFalse(
                        consent.getCommunityId(), consent.getPatientUserId(), consent.getCaregiverUserId())
                .forEach(earlier -> revoke(earlier, consent.getPatientUserId()));
        consentRecords.save(ConsentRecord.builder()
                .userId(consent.getPatientUserId())
                .consentPurpose(CAREGIVER_ACCESS)
                .granted(true)
                .collectionPoint("CAREGIVER")
                .noticeVersion(notice.getVersion())
                .build());
        return repo.save(consent);
    }

    /** A mistyped id must not open somebody's health records to a stranger, so the name has to match it. */
    private void requireNamedMember(CaregiverConsent consent) {
        Long id = consent.getCaregiverUserId();
        AppUser caregiver = id == null || id.equals(consent.getPatientUserId()) ? null : users.findById(id).orElse(null);
        if (caregiver == null || consent.getCaregiverName() == null
                || !consent.getCaregiverName().trim().equalsIgnoreCase(caregiver.getFullName().trim())
                || !memberships.getAuthorizedCommunityIds(caregiver).contains(consent.getCommunityId())) {
            throw new ManaCommunityException("No member of your community has that ID and name",
                    HttpStatus.BAD_REQUEST, "CAREGIVER_NOT_FOUND");
        }
        consent.setCaregiverName(caregiver.getFullName());
    }

    /** For a patient who withdraws the caregiver access consent as a whole. */
    @Transactional
    public void revokeAllForPatient(Long patientUserId) {
        repo.findByPatientUserIdAndRevokedFalse(patientUserId).forEach(consent -> revoke(consent, patientUserId));
    }

    @Transactional
    public CaregiverConsent revokeConsent(Long id, Long revokedBy) {
        CaregiverConsent c = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Consent not found"));
        // The caregiver may give up their own access.
        if (!AccessRules.isCaller(c.getCaregiverUserId())) {
            HealthRecordAccess.requirePatientOrOffice(c, "Consent");
        }
        return revoke(c, revokedBy);
    }

    private CaregiverConsent revoke(CaregiverConsent c, Long revokedBy) {
        c.setRevoked(true);
        c.setRevokedAt(Instant.now());
        c.setRevokedBy(revokedBy);
        c.setUpdatedAt(Instant.now());
        return repo.save(c);
    }

    @HealthDataAccess(recordType = "CAREGIVER_CONSENT", purpose = "PATIENT_VIEW")
    public List<CaregiverConsent> getActiveConsentsForPatient(Long communityId, Long patientUserId) {
        HealthDataIsolationGuard.assertNotCommunityFeedContext();
        return repo.findByCommunityIdAndPatientUserIdAndRevokedFalse(communityId, patientUserId);
    }

    @HealthDataAccess(recordType = "CAREGIVER_CONSENT", purpose = "CAREGIVER_VIEW")
    public List<CaregiverConsent> getActiveConsentsForCaregiver(Long communityId, Long caregiverUserId) {
        HealthDataIsolationGuard.assertNotCommunityFeedContext();
        List<CaregiverConsent> mine = repo.findByCommunityIdAndCaregiverUserIdAndRevokedFalse(communityId, caregiverUserId);
        Map<Long, String> names = users.findAllById(mine.stream().map(CaregiverConsent::getPatientUserId).distinct().toList())
                .stream().collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
        mine.forEach(consent -> consent.setPatientName(names.get(consent.getPatientUserId())));
        return mine;
    }
}
