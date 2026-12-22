package com.manacommunity.api.marketplace;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ParcelStatusMigrationTest {
    private static PostgreSQLContainer<?> postgres;
    private static Connection connection;
    private static final String schema = "mana_parcel_test_" + UUID.randomUUID().toString().replace("-", "");

    @BeforeAll
    static void setup() throws Exception {
        String url = System.getenv("MANA_LOCAL_TEST_DB_URL");
        if (url != null) {
            assumeTrue(url.startsWith("jdbc:postgresql://127.0.0.1:") || url.startsWith("jdbc:postgresql://localhost:"),
                    "Local database tests require a loopback PostgreSQL URL");
            connection = DriverManager.getConnection(url, System.getenv("MANA_LOCAL_TEST_DB_USER"), System.getenv("MANA_LOCAL_TEST_DB_PASSWORD"));
        } else {
            assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "PostgreSQL or Docker is required");
            postgres = new PostgreSQLContainer<>("postgres:16-alpine");
            postgres.start();
            connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        }
        try (var sql = connection.createStatement()) {
            sql.execute("CREATE SCHEMA " + schema);
            sql.execute("SET search_path TO " + schema);
            sql.execute(resource("V366__parcel_management.sql"));
            sql.execute("INSERT INTO parcel_log(community_id, flat_number, received_by) VALUES (7, 'TEST-1', 17)");
        }
    }

    private static String resource(String filename) throws Exception {
        try (var input = ParcelStatusMigrationTest.class.getResourceAsStream("/db/migration/" + filename)) {
            return new String(java.util.Objects.requireNonNull(input).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private long pendingCount() throws SQLException {
        try (var query = connection.prepareStatement("SELECT count(*) FROM parcel_log WHERE community_id = ? AND status = ?")) {
            query.setLong(1, 7);
            query.setString(2, "RECEIVED");
            try (var rows = query.executeQuery()) { rows.next(); return rows.getLong(1); }
        }
    }

    @Test
    void preservesRecordsAndSupportsStringBoundQueriesAndWrites() throws Exception {
        assertThatThrownBy(this::pendingCount).isInstanceOf(SQLException.class).hasMessageContaining("operator does not exist");
        try (var sql = connection.createStatement()) {
            sql.execute(resource("V732__parcel_status_string_mapping.sql").replace("manacommunity.", schema + "."));
        }
        assertThat(pendingCount()).isEqualTo(1);
        try (var update = connection.prepareStatement("UPDATE parcel_log SET status = ? WHERE flat_number = 'TEST-1'")) {
            update.setString(1, "PICKED_UP");
            assertThat(update.executeUpdate()).isEqualTo(1);
        }
        assertThat(pendingCount()).isZero();
        try (var update = connection.prepareStatement("UPDATE parcel_log SET status = ? WHERE flat_number = 'TEST-1'")) {
            update.setString(1, "INVALID");
            assertThatThrownBy(update::executeUpdate).isInstanceOf(SQLException.class).hasMessageContaining("ck_parcel_log_status");
        }
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (connection != null) {
            try (var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
            finally { connection.close(); }
        }
        if (postgres != null) postgres.stop();
    }
}
