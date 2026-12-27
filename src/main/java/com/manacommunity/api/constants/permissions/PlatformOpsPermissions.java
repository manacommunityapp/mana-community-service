package com.manacommunity.api.constants.permissions;

import java.util.List;

/**
 * Granular permissions for the SUPER_ADMIN Platform Control Center, separating
 * routine read-only observability from privileged operational mutations.
 */
public final class PlatformOpsPermissions {

    private PlatformOpsPermissions() {}

    public static final String VIEW_PLATFORM_OVERVIEW      = "VIEW_PLATFORM_OVERVIEW";
    public static final String VIEW_PLATFORM_ARCHITECTURE  = "VIEW_PLATFORM_ARCHITECTURE";
    public static final String VIEW_PLATFORM_LOGS          = "VIEW_PLATFORM_LOGS";
    public static final String EXPORT_PLATFORM_LOGS        = "EXPORT_PLATFORM_LOGS";
    public static final String VIEW_DATABASE_METADATA      = "VIEW_DATABASE_METADATA";
    public static final String VIEW_API_METRICS            = "VIEW_API_METRICS";
    public static final String VIEW_INFRASTRUCTURE         = "VIEW_INFRASTRUCTURE";
    public static final String VIEW_SECURITY_AUDIT         = "VIEW_SECURITY_AUDIT";
    public static final String MANAGE_FEATURE_FLAGS        = "MANAGE_FEATURE_FLAGS";
    public static final String MANAGE_PLATFORM_JOBS        = "MANAGE_PLATFORM_JOBS";
    public static final String RETRY_PLATFORM_JOB          = "RETRY_PLATFORM_JOB";
    public static final String ACKNOWLEDGE_INCIDENT        = "ACKNOWLEDGE_INCIDENT";
    public static final String REQUEST_DEPLOYMENT          = "REQUEST_DEPLOYMENT";
    public static final String APPROVE_DEPLOYMENT          = "APPROVE_DEPLOYMENT";
    public static final String MANAGE_PLATFORM_CONFIG      = "MANAGE_PLATFORM_CONFIGURATION";
    public static final String APPROVE_PLATFORM_CHANGE     = "APPROVE_PLATFORM_CHANGE";

    public static final List<String> ALL = List.of(
            VIEW_PLATFORM_OVERVIEW, VIEW_PLATFORM_ARCHITECTURE,
            VIEW_PLATFORM_LOGS, EXPORT_PLATFORM_LOGS,
            VIEW_DATABASE_METADATA, VIEW_API_METRICS,
            VIEW_INFRASTRUCTURE, VIEW_SECURITY_AUDIT,
            MANAGE_FEATURE_FLAGS, MANAGE_PLATFORM_JOBS,
            RETRY_PLATFORM_JOB, ACKNOWLEDGE_INCIDENT,
            REQUEST_DEPLOYMENT, APPROVE_DEPLOYMENT,
            MANAGE_PLATFORM_CONFIG, APPROVE_PLATFORM_CHANGE
    );
}
