package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.analytics.hub.AnalyticsReport.Point;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Runs the read-only queries behind analytics pages. Every query may use {@code :communityId}, {@code :userId},
 * {@code :from} (start of the first day), {@code :to} (start of the day after the last, so compare with
 * {@code <}). Pass other values through {@code extra}; never join them into the SQL text.
 */
@Component
public class AnalyticsSql {

    private static final int QUERY_TIMEOUT_SECONDS = 10;
    private static final int MAX_ROWS = 1000;
    /** Periods longer than this are drawn by month instead of by day. */
    private static final int MAX_DAILY_POINTS = 62;

    /** A figure for the period and for the one before it. */
    public record Change(BigDecimal current, BigDecimal previous) {}

    private final NamedParameterJdbcTemplate jdbc;

    public AnalyticsSql(DataSource dataSource) {
        JdbcTemplate template = new JdbcTemplate(dataSource);
        template.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        template.setMaxRows(MAX_ROWS);
        this.jdbc = new NamedParameterJdbcTemplate(template);
    }

    /** One number; null when the query returns SQL NULL, such as an average over no rows. */
    public BigDecimal number(AnalyticsQuery query, String sql) {
        return number(query, sql, Map.of());
    }

    public BigDecimal number(AnalyticsQuery query, String sql, Map<String, ?> extra) {
        return jdbc.queryForObject(sql, params(query, extra), BigDecimal.class);
    }

    /** One number for the period and the one before. The query must filter on {@code :from} and {@code :to}. */
    public Change change(AnalyticsQuery query, String sql) {
        return new Change(number(query, sql), number(query.previous(), sql));
    }

    /** One point per row: the first column is the label, the rest are the values. */
    public List<Point> points(AnalyticsQuery query, String sql) {
        return points(query, sql, Map.of());
    }

    public List<Point> points(AnalyticsQuery query, String sql, Map<String, ?> extra) {
        return jdbc.query(sql, params(query, extra), (rs, row) -> {
            int columns = rs.getMetaData().getColumnCount();
            List<BigDecimal> values = new ArrayList<>();
            for (int column = 2; column <= columns; column++) {
                BigDecimal value = rs.getBigDecimal(column);
                values.add(value == null ? BigDecimal.ZERO : value);
            }
            return new Point(label(rs.getString(1)), values);
        });
    }

    /**
     * A figure over time, with a zero for each day (or month, in long periods) without records. Each query returns
     * a date and a number that can be added up (a count or a sum, not an average); each becomes one series.
     */
    public List<Point> trend(AnalyticsQuery query, String... seriesSql) {
        return trend(query, Map.of(), seriesSql);
    }

    public List<Point> trend(AnalyticsQuery query, Map<String, ?> extra, String... seriesSql) {
        boolean daily = query.days() <= MAX_DAILY_POINTS;
        Map<String, BigDecimal[]> buckets = new LinkedHashMap<>();
        for (LocalDate day = query.from(); !day.isAfter(query.to()); day = day.plusDays(1)) {
            buckets.computeIfAbsent(bucket(day, daily), key -> zeros(seriesSql.length));
        }
        MapSqlParameterSource params = params(query, extra);
        for (int i = 0; i < seriesSql.length; i++) {
            int series = i;
            jdbc.query(seriesSql[i], params, rs -> {
                java.sql.Date day = rs.getDate(1);
                BigDecimal value = rs.getBigDecimal(2);
                BigDecimal[] bucket = day == null ? null : buckets.get(bucket(day.toLocalDate(), daily));
                if (bucket != null && value != null) {
                    bucket[series] = bucket[series].add(value);
                }
            });
        }
        return buckets.entrySet().stream().map(e -> new Point(e.getKey(), List.of(e.getValue()))).toList();
    }

    /** Rows for a table, keyed by lower-case column name. Limit them in the query. */
    public List<Map<String, Object>> rows(AnalyticsQuery query, String sql) {
        return rows(query, sql, Map.of());
    }

    public List<Map<String, Object>> rows(AnalyticsQuery query, String sql, Map<String, ?> extra) {
        return jdbc.query(sql, params(query, extra), (rs, row) -> {
            Map<String, Object> values = new TreeMap<>();
            for (int column = 1; column <= rs.getMetaData().getColumnCount(); column++) {
                Object value = rs.getObject(column);
                values.put(rs.getMetaData().getColumnLabel(column).toLowerCase(java.util.Locale.ROOT),
                        value == null || value instanceof Number ? value : rs.getString(column));
            }
            return values;
        });
    }

    /** {@code part} as a percentage of {@code whole}; null when there is no whole. */
    public static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        if (part == null || whole == null || whole.signum() == 0) {
            return null;
        }
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, 1, java.math.RoundingMode.HALF_UP);
    }

    public static Change percent(Change part, Change whole) {
        return new Change(percent(part.current(), whole.current()), percent(part.previous(), whole.previous()));
    }

    private static MapSqlParameterSource params(AnalyticsQuery query, Map<String, ?> extra) {
        return new MapSqlParameterSource(extra)
                .addValue("communityId", query.communityId())
                .addValue("userId", query.userId())
                .addValue("from", query.from().atStartOfDay())
                .addValue("to", query.to().plusDays(1).atStartOfDay());
    }

    private static BigDecimal[] zeros(int length) {
        BigDecimal[] values = new BigDecimal[length];
        java.util.Arrays.fill(values, BigDecimal.ZERO);
        return values;
    }

    private static String bucket(LocalDate day, boolean daily) {
        return daily ? day.toString() : YearMonth.from(day).toString();
    }

    /** Turns a stored constant such as IN_PROGRESS into "In progress"; other text is kept as it is. */
    private static String label(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Not set";
        }
        if (!raw.matches("[A-Z][A-Z0-9]*(_[A-Z0-9]+)*") || raw.length() <= 3) {
            return raw;
        }
        String words = raw.replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }
}
