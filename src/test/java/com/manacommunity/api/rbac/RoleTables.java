package com.manacommunity.api.rbac;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Empty roles and role_permissions tables for trying a grant migration: on H2, or on a local PostgreSQL when
 * MANA_LOCAL_TEST_DB_URL is set.
 */
final class RoleTables implements AutoCloseable {

    private final String schema = "mana_grant_test_" + UUID.randomUUID().toString().replace("-", "");
    private final Connection connection;

    RoleTables() throws SQLException {
        String url = System.getenv("MANA_LOCAL_TEST_DB_URL");
        if (url != null) {
            assumeTrue(url.startsWith("jdbc:postgresql://127.0.0.1:") || url.startsWith("jdbc:postgresql://localhost:"),
                    "Local database tests require a loopback PostgreSQL URL");
            connection = DriverManager.getConnection(url, System.getenv("MANA_LOCAL_TEST_DB_USER"),
                    System.getenv("MANA_LOCAL_TEST_DB_PASSWORD"));
        } else {
            connection = DriverManager.getConnection(
                    "jdbc:h2:mem:" + schema + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH");
        }
        run("CREATE SCHEMA " + schema);
        run("SET " + (url != null ? "search_path TO " : "SCHEMA ") + schema);
        run("CREATE TABLE roles (id BIGINT PRIMARY KEY, name VARCHAR(255) NOT NULL, community_id BIGINT)");
        run("CREATE TABLE role_permissions (id BIGSERIAL PRIMARY KEY, role VARCHAR(50), role_id BIGINT, "
                + "permission_key VARCHAR(100) NOT NULL, user_id BIGINT, UNIQUE (role_id, permission_key, user_id))");
    }

    /** Runs migration SQL, which may name the manacommunity schema. */
    void migrate(String sql) throws SQLException {
        run(sql.replace("manacommunity.", schema + "."));
    }

    void role(long id, String name, Long communityId, String... permissions) throws SQLException {
        run("INSERT INTO roles (id, name, community_id) VALUES (" + id + ", '" + name + "', " + communityId + ")");
        for (String permission : permissions) {
            run("INSERT INTO role_permissions (role, role_id, permission_key) VALUES ('" + name + "', " + id + ", '"
                    + permission + "')");
        }
    }

    Set<String> permissionsOf(long roleId) throws SQLException {
        return strings("SELECT permission_key FROM role_permissions WHERE user_id IS NULL AND role_id = " + roleId);
    }

    Set<String> strings(String query) throws SQLException {
        Set<String> found = new TreeSet<>();
        try (var sql = connection.createStatement(); var rows = sql.executeQuery(query)) {
            while (rows.next()) found.add(rows.getString(1));
        }
        return found;
    }

    long count(String where) throws SQLException {
        try (var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT COUNT(*) FROM role_permissions WHERE " + where)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    void run(String statement) throws SQLException {
        try (var sql = connection.createStatement()) {
            sql.execute(statement);
        }
    }

    @Override
    public void close() throws SQLException {
        try (connection) {
            run("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }
}
