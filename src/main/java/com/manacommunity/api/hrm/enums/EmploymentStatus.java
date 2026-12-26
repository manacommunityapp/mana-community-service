package com.manacommunity.api.hrm.enums;

public enum EmploymentStatus {
    ACTIVE,
    ON_NOTICE,
    SUSPENDED,
    TERMINATED,
    RESIGNED,
    RETIRED;

    /** Still working here. HR roles count only while this is true; people serving notice keep theirs until they leave. */
    public boolean isWorking() {
        return this == ACTIVE || this == ON_NOTICE;
    }
}
