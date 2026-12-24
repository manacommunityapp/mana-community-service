package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Point;
import com.manacommunity.api.analytics.hub.AnalyticsSql;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Counts by hour of the day, with a zero for each hour without records so that quiet hours show as quiet. */
final class HourOfDay {

    private HourOfDay() {}

    /** Each query returns an hour (0 to 23) and a count; each becomes one series. Empty when nothing was recorded. */
    static List<Point> points(AnalyticsSql sql, AnalyticsQuery query, String... seriesSql) {
        BigDecimal[][] hours = new BigDecimal[24][seriesSql.length];
        for (BigDecimal[] hour : hours) {
            Arrays.fill(hour, BigDecimal.ZERO);
        }
        boolean recorded = false;
        for (int series = 0; series < seriesSql.length; series++) {
            for (Point point : sql.points(query, seriesSql[series])) {
                hours[new BigDecimal(point.label()).intValue()][series] = point.values().get(0);
                recorded = true;
            }
        }
        List<Point> points = new ArrayList<>();
        for (int hour = 0; recorded && hour < hours.length; hour++) {
            points.add(new Point(String.format("%02d:00", hour), List.of(hours[hour])));
        }
        return points;
    }
}
