package com.manacommunity.api.analytics.hub;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** What a page is asked for: whose records, and which days (both ends included). */
public record AnalyticsQuery(Long communityId, Long userId, LocalDate from, LocalDate to) {

    public static final int MAX_DAYS = 366;

    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    /** The same number of days immediately before this period. */
    public AnalyticsQuery previous() {
        return new AnalyticsQuery(communityId, userId, from.minusDays(days()), from.minusDays(1));
    }
}
