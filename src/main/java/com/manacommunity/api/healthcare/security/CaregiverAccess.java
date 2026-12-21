package com.manacommunity.api.healthcare.security;

import com.manacommunity.api.healthcare.entity.CaregiverConsent;
import com.manacommunity.api.healthcare.repository.CaregiverConsentRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Set;

/** Whether the caller holds a patient's current consent, and what it covers. Used in access rules. */
@Component("caregiverAccess")
@RequiredArgsConstructor
public class CaregiverAccess {

    public static final String VIEW_RECORDS = "VIEW_RECORDS";
    public static final String RECEIVE_REPORTS = "RECEIVE_REPORTS";

    private final CaregiverConsentRepository consents;

    public boolean mayViewRecords(Long patientUserId) {
        return holds(patientUserId, Set.of(VIEW_RECORDS));
    }

    public boolean mayViewReports(Long patientUserId) {
        return holds(patientUserId, Set.of(VIEW_RECORDS, RECEIVE_REPORTS));
    }

    private boolean holds(Long patientUserId, Set<String> anyOf) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (patientUserId == null || authentication == null
                || !(authentication.getPrincipal() instanceof UserPrincipal caller) || caller.getCommunityId() == null) {
            return false;
        }
        LocalDate today = LocalDate.now();
        return consents.findByCommunityIdAndPatientUserIdAndCaregiverUserIdAndRevokedFalse(
                        caller.getCommunityId(), patientUserId, caller.getUserId()).stream()
                .filter(consent -> isCurrent(consent, today))
                .flatMap(consent -> Arrays.stream(consent.getConsentScope().split(",")))
                .anyMatch(scope -> anyOf.contains(scope.trim()));
    }

    private static boolean isCurrent(CaregiverConsent consent, LocalDate today) {
        return !consent.getValidFrom().isAfter(today)
                && (consent.getValidUntil() == null || !consent.getValidUntil().isBefore(today));
    }
}
