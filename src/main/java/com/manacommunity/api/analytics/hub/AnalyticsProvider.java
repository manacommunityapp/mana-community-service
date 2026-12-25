package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;

/**
 * Supplies the analytics pages of one module. Declare an implementation as a Spring component and it appears
 * in the hub; {@link AnalyticsHubService} has already checked access when {@link #build} is called.
 *
 * <p>Implementations only read. Every COMMUNITY query must filter on {@code :communityId} and every PERSONAL
 * query on {@code :userId}. A figure the system does not record is left out, or explained with
 * {@link AnalyticsReport.Builder#note}; it is never estimated.
 */
public interface AnalyticsProvider {

    AnalyticsModule module();

    /** Optional domain-specific access check used by {@link AnalyticsModule.Scope#WORKSPACE} providers. */
    default boolean canAccess(UserPrincipal principal, AppUser user) {
        return true;
    }

    void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report);
}
