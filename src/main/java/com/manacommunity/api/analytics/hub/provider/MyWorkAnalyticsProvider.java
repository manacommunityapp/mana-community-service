package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Personal workforce/employee analytics (own HR check-ins and leave requests).
 * Strictly scoped to {@code :userId}.
 */
@Component
@RequiredArgsConstructor
public class MyWorkAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "my-work", "My attendance & leaves", "Personal",
            "Your personal work attendance check-ins and leave request history",
            AnalyticsModule.Scope.PERSONAL,
            List.of(),
            List.of(),
            List.of(
                    new Page("overview", "Overview", "Your attendance check-ins, hours and leave requests")));

    private static final String ATT =
            " FROM manacommunity.hr_attendance a JOIN manacommunity.hr_employees e ON e.id = a.employee_id"
            + " WHERE e.mana_user_id = :userId AND a.attendance_date >= :from AND a.attendance_date < :to ";

    private static final String LEAVES =
            " FROM manacommunity.hr_leave_requests l JOIN manacommunity.hr_employees e ON e.id = l.employee_id"
            + " WHERE e.mana_user_id = :userId AND l.created_at >= :from AND l.created_at < :to ";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        if (!"overview".equals(page)) throw new IllegalArgumentException(page);
        report.kpi("check-ins", "Days checked in", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ATT), Better.UP, "/workforce")
                .kpi("present-days", "Present days", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ATT + "AND UPPER(a.attendance_status) IN ('PRESENT','LATE')"), Better.UP, "/workforce")
                .kpi("leave-requests", "Leave requests", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LEAVES), Better.NEITHER, "/workforce")
                .kpi("approved-leaves", "Approved leaves", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LEAVES + "AND UPPER(l.approval_status) = 'APPROVED'"), Better.NEITHER, "/workforce")
                .chart("attendance-trend", "Daily work check-ins", ChartType.BAR, Unit.COUNT, "Check-ins",
                        sql.trend(query, "SELECT a.attendance_date, COUNT(*)" + ATT + "GROUP BY a.attendance_date"))
                .note("Shows only your own employee attendance and leave records.");
    }
}
