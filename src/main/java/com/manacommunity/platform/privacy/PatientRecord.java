package com.manacommunity.platform.privacy;

/** A health record about one patient. Reads of it can be logged against that patient. */
public interface PatientRecord {
    Long getId();

    Long getPatientUserId();

    Long getCommunityId();
}
