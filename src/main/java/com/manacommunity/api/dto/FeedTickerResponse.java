package com.manacommunity.api.dto;

import java.util.List;

/**
 * Lightweight, community-scoped payload for the Feed page alert ticker.
 * Replaces the full /events/all, /tournaments/all, and /notifications/summary calls
 * with minimal projection fields.
 */
public record FeedTickerResponse(
        List<EventTickerItem> events,
        List<TournamentTickerItem> tournaments,
        List<NotificationSummaryResponse> notices
) {
    public record EventTickerItem(
            Long id,
            String title,
            String type,
            String category,
            String status,
            String startDate,
            String endDate,
            String startTime,
            String endTime,
            String venue,
            String location,
            String priceType
    ) {}

    public record TournamentTickerItem(
            Long id,
            String name,
            String registrationStatus,
            String eventDateStart,
            String eventDateEnd,
            String registrationDateStart,
            String registrationDateEnd,
            String startTime,
            String dueTime,
            String venueName,
            String updatedAt
    ) {}
}
