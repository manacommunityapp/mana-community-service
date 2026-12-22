package com.manacommunity.api.healthcare.security;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.platform.privacy.PatientRecord;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

/**
 * Who may see or change healthcare records: the patient, for their own, and the administrators of the
 * society the record is in. Estate, facility and gate staff are office staff elsewhere, but not here.
 * A caregiver may read what the patient's consent covers, and change nothing.
 */
public final class HealthRecordAccess {

    public static final String OFFICE = "hasAnyRole('SUPER_ADMIN','ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN')";
    /** For addresses that name the patient as {@code patientUserId}. */
    public static final String PATIENT_OR_OFFICE = "#patientUserId == principal.id or " + OFFICE;
    /** For addresses that name the patient as {@code patientId}. */
    public static final String PATIENT_ID_OR_OFFICE = "#patientId == principal.id or " + OFFICE;

    /** {@link #PATIENT_OR_OFFICE}, and caregivers allowed to view the patient's records. */
    public static final String PATIENT_CAREGIVER_OR_OFFICE =
            PATIENT_OR_OFFICE + " or @caregiverAccess.mayViewRecords(#patientUserId)";
    /** {@link #PATIENT_ID_OR_OFFICE}, and caregivers allowed to receive the patient's reports. */
    public static final String REPORTS_FOR_PATIENT_ID =
            PATIENT_ID_OR_OFFICE + " or @caregiverAccess.mayViewReports(#patientId)";

    private static final Set<String> OFFICE_AUTHORITIES =
            Set.of("ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_SOCIETY_ADMIN", "ROLE_COMMUNITY_ADMIN");

    private HealthRecordAccess() {
    }

    /** For a record that has just been loaded. Answers "not found", so that its existence is not confirmed. */
    public static void requirePatientOrOffice(PatientRecord record, String name) {
        if (AccessRules.isCaller(record.getPatientUserId())) {
            return;
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean office = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> OFFICE_AUTHORITIES.contains(a.getAuthority()));
        if (!office) {
            throw new ResourceNotFoundException(name + " not found");
        }
        AccessRules.requireCallersSociety(record.getCommunityId(), name);
    }

    /** The caller's own society; one they ask for counts only if they have none and are a platform admin. */
    public static Long societyFor(UserPrincipal caller, Long requested) {
        if (caller.getCommunityId() != null) {
            return caller.getCommunityId();
        }
        if (requested != null) {
            AccessRules.requireCallersSociety(requested, "Society");
        }
        return requested;
    }
}
