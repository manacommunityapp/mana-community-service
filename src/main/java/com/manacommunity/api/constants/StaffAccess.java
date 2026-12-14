package com.manacommunity.api.constants;

/** {@code @PreAuthorize} expressions for the community's operations screens. */
public final class StaffAccess {

    private StaffAccess() {
    }

    /** Management and staff. */
    public static final String MANAGEMENT =
            "hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','SOCIETY_ADMIN','ESTATE_MANAGER',"
                    + "'FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')";

    /** Management, staff and the security desk. */
    public static final String SECURITY_DESK =
            "hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','SOCIETY_ADMIN','ESTATE_MANAGER',"
                    + "'FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF',"
                    + "'GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF')";
}
