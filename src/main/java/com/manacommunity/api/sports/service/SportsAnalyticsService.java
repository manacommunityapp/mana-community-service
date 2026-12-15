package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.dto.SportsAnalyticsResponse;
import com.manacommunity.api.user.model.AppUser;

import java.time.LocalDate;
import java.util.List;

public interface SportsAnalyticsService {
    SportsAnalyticsResponse getAnalytics(AppUser user, Long communityId);

    SportsAnalyticsResponse getAnalytics(AppUser user, Long communityId, Long sportId, LocalDate fromDate, LocalDate toDate);

    List<SportsAnalyticsResponse.EventReadinessMetric> getEventReadiness(AppUser user, Long communityId, Long sportId);

    SportsAnalyticsResponse.SchedulingAnalytics getSchedulingAnalytics(AppUser user, Long communityId, Long sportId);

    SportsAnalyticsResponse.CricketAnalyticsSummary getCricketAnalytics(AppUser user, Long communityId);

    SportsAnalyticsResponse.DashboardDataPayload getDashboardData(AppUser user, Long communityId);
}
