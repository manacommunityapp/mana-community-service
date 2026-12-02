package com.manacommunity.api.education;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Live PostgreSQL verification test for Education Flyway migrations V615-V632,
 * fail-closed RLS enablement across education_* tables, and cross-community policy checks.
 *
 * Skips automatically when DB_PASSWORD is absent so offline unit CI stays green;
 * runs against localhost:5432/manacommunity (or DB_URL) whenever DB_PASSWORD is exported.
 */
class EducationLivePostgresIntegrationTest {

    @Test
    void verifiesMigrationsV615ThroughV632AndRlsEnablementAgainstLivePostgres() throws Exception {
        String password = System.getenv("DB_PASSWORD");
        Assumptions.assumeTrue(password != null && !password.isBlank(),
                "Requires DB_PASSWORD env var pointing to live PostgreSQL manacommunity instance");

        String url = System.getenv("DB_URL");
        if (url == null || url.isBlank()) {
            url = "jdbc:postgresql://localhost:5432/manacommunity?currentSchema=manacommunity";
        }
        String user = System.getenv("DB_USERNAME");
        if (user == null || user.isBlank()) {
            user = "postgres";
        }

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE success = FALSE) AS failed " +
                            "FROM manacommunity.flyway_schema_history WHERE version ~ '^6(1[5-9]|2[0-9]|3[0-7])$'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt("total")).isGreaterThanOrEqualTo(22);
                assertThat(rs.getInt("failed")).isZero();
            }

            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) AS missing_rls FROM pg_class c " +
                            "JOIN pg_namespace n ON n.oid = c.relnamespace " +
                            "WHERE n.nspname = 'manacommunity' AND c.relkind = 'r' " +
                            "AND c.relname LIKE 'education\\_%' ESCAPE '\\' AND c.relrowsecurity = FALSE")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt("missing_rls")).isZero();
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM pg_policies WHERE schemaname='manacommunity' AND tablename='education_moderation_reports'");
                 ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isGreaterThanOrEqualTo(3);
            }

            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.routine_privileges " +
                            "WHERE routine_schema='manacommunity' AND routine_name='education_edusys_connector_lookup' AND grantee='PUBLIC'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isZero();
            }

            try (ResultSet rs = st.executeQuery(
                    "SELECT pg_get_function_result(p.oid) FROM pg_proc p " +
                            "JOIN pg_namespace n ON n.oid=p.pronamespace " +
                            "WHERE n.nspname='manacommunity' AND p.proname='education_edusys_connector_lookup'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).doesNotContain("webhook_secret");
            }
        }
    }
}
