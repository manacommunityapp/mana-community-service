package com.manacommunity.api.analytics.hub;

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

    void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report);
}
