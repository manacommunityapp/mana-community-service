package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class HrAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new HrAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void workforceAttendanceLeavesAndPayrollStayWithinSociety() {
        long org1 = org(COMMUNITY, "Society Ops");
        long org2 = org(OTHER_COMMUNITY, "Other Ops");

        long e1 = employee(org1, "FULL_TIME", "ACTIVE");
        long e2 = employee(org2, "FULL_TIME", "ACTIVE");

        attendance(org1, e1, TODAY.minusDays(1), "PRESENT", 480, 60, true);
        attendance(org1, e1, TODAY, "ABSENT", 0, 0, false);
        attendance(org2, e2, TODAY, "PRESENT", 480, 120, true);

        leaveRequest(org1, e1, "APPROVED", 2.0);
        leaveRequest(org1, e1, "PENDING", 1.0);
        leaveRequest(org2, e2, "APPROVED", 5.0);

        payrollRun(org1, 10, 2026, "APPROVED", 25, new BigDecimal("500000.00"), new BigDecimal("450000.00"));
        payrollRun(org2, 10, 2026, "APPROVED", 40, new BigDecimal("900000.00"), new BigDecimal("800000.00"));

        contractor(org1, "Security", true, true);
        contractor(org2, "Housekeeping", true, true);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "employees").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "attendance-rate").value()).isEqualByComparingTo("50.0");
        assertThat(kpi(overview, "pending-leaves").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "contractors").value()).isEqualByComparingTo("1");

        AnalyticsReport att = report("attendance");
        assertThat(kpi(att, "present").value()).isEqualByComparingTo("1");
        assertThat(kpi(att, "overtime").value()).isEqualByComparingTo("1");

        AnalyticsReport leaves = report("leaves");
        assertThat(kpi(leaves, "days").value()).isEqualByComparingTo("2");

        AnalyticsReport payroll = report("payroll");
        assertThat(kpi(payroll, "gross").value()).isEqualByComparingTo("500000.00");
        assertThat(kpi(payroll, "net").value()).isEqualByComparingTo("450000.00");
        assertThat(kpi(payroll, "kyc-contractors").value()).isEqualByComparingTo("1");
    }

    private long org(long communityId, String name) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.hr_organizations (id, community_id, organization_name, organization_type,"
                        + " is_active, daily_work_hours, overtime_threshold_minutes, weekly_work_hours,"
                        + " pf_restrict_to_wage_ceiling, created_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, communityId, name, "APARTMENT_ASSOCIATION", true, 8, 480, 48, true, NOW.minusDays(10));
        return id;
    }

    private long employee(long orgId, String type, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.hr_employees (id, organization_id, mana_user_id, employee_code,"
                        + " first_name, employment_type, employment_status, tax_regime, pf_applicable, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, orgId, USER + id, "EMP-" + id, "Staff" + id, type, status, "NEW", true, NOW.minusDays(5));
        return id;
    }

    private void attendance(long orgId, long empId, LocalDate date, String status, int workMins, int otMins, boolean otApproved) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.hr_attendance (id, organization_id, employee_id, attendance_date,"
                        + " total_work_minutes, attendance_status, overtime_minutes, overtime_approved, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?)",
                id, orgId, empId, date, workMins, status, otMins, otApproved, NOW.minusHours(2));
    }

    private void leaveRequest(long orgId, long empId, String status, double days) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.hr_leave_requests (id, organization_id, employee_id, leave_type_id,"
                        + " from_date, to_date, total_days, approval_status, is_half_day, approval_level, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, orgId, empId, 1L, TODAY, TODAY.plusDays(1), days, status, false, 1, NOW.minusHours(3));
    }

    private void payrollRun(long orgId, int month, int year, String status, int count, BigDecimal gross, BigDecimal net) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.hr_payroll_runs (id, organization_id, payroll_month, payroll_year,"
                        + " status, total_gross, total_deductions, total_net, employee_count, self_approved, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, orgId, month, year, status, gross, gross.subtract(net), net, count, false, NOW.minusHours(2));
    }

    private void contractor(long orgId, String category, boolean kyc, boolean safety) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.hr_contractor_worker (id, agency_id, organization_id, worker_code,"
                        + " full_name, category, kyc_verified, dpdp_consent_signed, safety_training_passed, status, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, 1L, orgId, "CW-" + id, "Worker " + id, category, kyc, true, safety, "ACTIVE", NOW.minusDays(2));
    }
}
