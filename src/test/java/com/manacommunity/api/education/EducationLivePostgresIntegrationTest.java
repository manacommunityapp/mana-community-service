package com.manacommunity.api.education;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Live PostgreSQL verification test for Education Flyway migrations V615-V637,
 * fail-closed RLS + FORCE ROW LEVEL SECURITY enablement across all education_* tables,
 * and unique idempotency index verification (EduSys connector tables deferred/excluded).
 *
 * Runs against localhost:5432/manacommunity (or DB_URL) whenever DB_PASSWORD is exported;
 * set REQUIRE_LIVE_POSTGRES=true in release/staging pipelines to fail instead of skipping.
 */
class EducationLivePostgresIntegrationTest {

    @Test
    void verifiesMigrationsV615ThroughV637AndRlsEnablementAgainstLivePostgres() throws Exception {
        String password = System.getenv("DB_PASSWORD");
        boolean requireLive = "true".equalsIgnoreCase(System.getenv("REQUIRE_LIVE_POSTGRES"));
        if (password == null || password.isBlank()) {
            if (requireLive) {
                fail("REQUIRE_LIVE_POSTGRES=true but DB_PASSWORD is missing — refusing to skip live database verification");
            }
            Assumptions.assumeTrue(false,
                    "Requires DB_PASSWORD env var pointing to live PostgreSQL manacommunity instance");
        }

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
                            "AND c.relname LIKE 'education\\_%' ESCAPE '\\' AND (c.relrowsecurity = FALSE OR c.relforcerowsecurity = FALSE)")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt("missing_rls")).isZero();
            }

            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM pg_indexes WHERE schemaname='manacommunity' AND indexname = 'uq_edu_transport_boarding_qr_hash'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isGreaterThanOrEqualTo(1);
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM pg_policies WHERE schemaname='manacommunity' AND tablename='education_moderation_reports'");
                 ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isGreaterThanOrEqualTo(3);
            }
        }
    }
}
