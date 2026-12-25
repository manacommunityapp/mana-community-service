package com.manacommunity.api.analytics.hub;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The content of one analytics page, in a form the web and mobile apps can draw without knowing the module. */
public record AnalyticsReport(
        String module,
        String page,
        LocalDate from,
        LocalDate to,
        Instant generatedAt,
        List<Kpi> kpis,
        List<Attention> attention,
        List<Chart> charts,
        List<Table> tables,
        List<String> notes
) {
    public enum Unit { COUNT, CURRENCY, PERCENT, HOURS, MINUTES, RATING }

    /** Which direction of change is good news. */
    public enum Better { UP, DOWN, NEITHER }

    public enum Severity { INFO, WARNING, CRITICAL }

    public enum ChartType { LINE, BAR, DONUT, FUNNEL }

    /**
     * @param value    null when there is nothing to measure, e.g. an average over no records
     * @param previous the same figure for the preceding period; null when it is a present-moment figure
     * @param link     in-app address of the records behind the figure, or null
     */
    public record Kpi(String key, String label, BigDecimal value, Unit unit, BigDecimal previous, Better better,
                      String link) {}

    public record Attention(String key, String label, long count, Severity severity, String link) {}

    public record Point(String label, List<BigDecimal> values) {}

    public record Chart(String key, String title, ChartType type, Unit unit, List<String> series,
                        List<Point> points) {}

    /** @param unit how to format the column; null for text */
    public record Column(String key, String label, Unit unit) {
        public static Column text(String key, String label) {
            return new Column(key, label, null);
        }
    }

    public record Table(String key, String title, List<Column> columns, List<Map<String, Object>> rows) {}

    public static final class Builder {
        private final List<Kpi> kpis = new ArrayList<>();
        private final List<Attention> attention = new ArrayList<>();
        private final List<Chart> charts = new ArrayList<>();
        private final List<Table> tables = new ArrayList<>();
        private final List<String> notes = new ArrayList<>();

        /** A figure as it stands now, with nothing to compare it to. */
        public Builder kpi(String key, String label, Unit unit, BigDecimal value, String link) {
            kpis.add(new Kpi(key, label, value, unit, null, Better.NEITHER, link));
            return this;
        }

        /** A figure for the period, compared with the period before. */
        public Builder kpi(String key, String label, Unit unit, AnalyticsSql.Change change, Better better,
                           String link) {
            kpis.add(new Kpi(key, label, change.current(), unit, change.previous(), better, link));
            return this;
        }

        /** Something to act on. Left out when there is none. */
        public Builder attention(String key, String label, BigDecimal count, Severity severity, String link) {
            if (count != null && count.signum() > 0) {
                attention.add(new Attention(key, label, count.longValue(), severity, link));
            }
            return this;
        }

        public Builder chart(String key, String title, ChartType type, Unit unit, String series, List<Point> points) {
            return chart(key, title, type, unit, List.of(series), points);
        }

        public Builder chart(String key, String title, ChartType type, Unit unit, List<String> series,
                             List<Point> points) {
            charts.add(new Chart(key, title, type, unit, series, points));
            return this;
        }

        public Builder table(String key, String title, List<Column> columns, List<Map<String, Object>> rows) {
            tables.add(new Table(key, title, columns, rows));
            return this;
        }

        public Builder note(String note) {
            notes.add(note);
            return this;
        }

        public AnalyticsReport build(String module, String page, AnalyticsQuery query) {
            return new AnalyticsReport(module, page, query.from(), query.to(), Instant.now(), List.copyOf(kpis),
                    List.copyOf(attention), List.copyOf(charts), List.copyOf(tables), List.copyOf(notes));
        }
    }
}
