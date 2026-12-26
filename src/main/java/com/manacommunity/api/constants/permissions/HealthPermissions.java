package com.manacommunity.api.constants.permissions;

import java.util.List;

/**
 * For office staff who work with the society's healthcare records. No role holds these unless an administrator
 * gives them, so they are left out of PermissionConstants.ALL_PERMISSIONS, which built-in roles are made from.
 */
public final class HealthPermissions {
    private HealthPermissions() {}

    public static final String VIEW_HEALTHCARE_ADMIN = "View Healthcare Admin";
    public static final String MANAGE_HEALTHCARE     = "Manage Healthcare";

    public static final List<String> ALL = List.of(VIEW_HEALTHCARE_ADMIN, MANAGE_HEALTHCARE);
}
