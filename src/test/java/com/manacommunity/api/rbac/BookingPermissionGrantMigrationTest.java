package com.manacommunity.api.rbac;

import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.constants.permissions.AmenityPermissions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs V807 on H2, or on a local PostgreSQL when MANA_LOCAL_TEST_DB_URL is set.
 */
class BookingPermissionGrantMigrationTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V807__grant_booking_and_visitor_pass_permissions.sql");

    private final String schema = "mana_grant_test_" + UUID.randomUUID().toString().replace("-", "");
    private Connection connection;

    @BeforeEach
    void createTables() throws Exception {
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
        run("CREATE TABLE " + schema + ".roles (id BIGINT PRIMARY KEY, name VARCHAR(255) NOT NULL, community_id BIGINT)");
        run("CREATE TABLE " + schema + ".role_permissions (id BIGSERIAL PRIMARY KEY, role VARCHAR(50), role_id BIGINT, "
                + "permission_key VARCHAR(100) NOT NULL, user_id BIGINT, UNIQUE (role_id, permission_key, user_id))");
    }

    @AfterEach
    void dropTables() throws Exception {
        if (connection != null) {
            run("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            connection.close();
        }
    }

    @Test
    void residentsOfAnOlderCommunityCanBookAndCreateVisitorPasses() throws Exception {
        role(1, "USER", 2L, "View Amenities", "View Visitors", "View Feed");
        role(2, "MEMBER", 2L, "View Amenities", "View Visitors");

        migrate();

        assertThat(permissionsOf(1)).containsExactlyInAnyOrder(
                "View Amenities", "View Visitors", "View Feed", "View Resource Booking", "Create Visitor Pass");
        assertThat(permissionsOf(2)).contains("View Resource Booking", "Create Visitor Pass");
    }

    @Test
    void administratorsReceiveEveryFacilityPermission() throws Exception {
        role(1, "ADMIN", 2L, "View Amenities", "Book Amenity", "Manage Amenities");
        role(2, "COMMUNITY_ADMIN", 2L, "View Amenities", "Book Amenity", "Manage Amenities");
        role(3, "BOOKINGS_ADMIN", 2L, "View Amenities", "Book Amenity", "Manage Amenities");

        migrate();

        for (long id = 1; id <= 3; id++) {
            assertThat(permissionsOf(id)).containsExactlyInAnyOrderElementsOf(AmenityPermissions.ALL);
        }
    }

    @Test
    void aRoleWithNothingSavedKeepsItsBuiltInPermissions() throws Exception {
        role(1, "USER", 2L);
        role(2, "ADMIN", 2L);

        migrate();

        assertThat(permissionsOf(1)).isEmpty();
        assertThat(permissionsOf(2)).isEmpty();
    }

    @Test
    void aFeatureTheCommunityTookAwayStaysAway() throws Exception {
        role(1, "USER", 2L, "View Feed", "View Visitors");
        role(2, "ADMIN", 2L, "View Amenities");

        migrate();

        assertThat(permissionsOf(1)).containsExactlyInAnyOrder("View Feed", "View Visitors", "Create Visitor Pass");
        assertThat(permissionsOf(2)).containsExactly("View Amenities");
    }

    @Test
    void otherRolesAndPersonalListsAreUntouched() throws Exception {
        role(1, "VENDOR", 2L, "View Amenities", "View Visitors", "Manage Amenities");
        role(2, "USER", 2L);
        run("INSERT INTO " + schema + ".role_permissions (role, role_id, permission_key, user_id) "
                + "VALUES ('USER', 2, 'View Amenities', 77)");

        migrate();

        assertThat(permissionsOf(1)).containsExactlyInAnyOrder("View Amenities", "View Visitors", "Manage Amenities");
        assertThat(permissionsOf(2)).isEmpty();
        assertThat(count("user_id = 77")).isEqualTo(1);
    }

    @Test
    void runningItAgainAddsNothing() throws Exception {
        role(1, "USER", 2L, "View Amenities", "View Visitors", "View Resource Booking");
        role(2, "user", null, "View Amenities");

        migrate();
        long once = count("TRUE");
        migrate();

        assertThat(count("TRUE")).isEqualTo(once).isEqualTo(6);
        assertThat(permissionsOf(2)).containsExactlyInAnyOrder("View Amenities", "View Resource Booking");
    }

    @Test
    void onlyGrantsWhatNewCommunitiesGetByDefault() throws Exception {
        List<String> roles = List.of("USER", "MEMBER", "ADMIN", "COMMUNITY_ADMIN", "BOOKINGS_ADMIN");
        for (int i = 0; i < roles.size(); i++) {
            role(i + 1, roles.get(i), 2L, "View Amenities", "View Visitors", "Manage Amenities");
        }

        migrate();

        for (int i = 0; i < roles.size(); i++) {
            Set<String> granted = permissionsOf(i + 1);
            granted.removeAll(Set.of("View Amenities", "View Visitors", "Manage Amenities"));
            assertThat(PermissionConstants.getPermissionsForRole(roles.get(i))).as(roles.get(i)).containsAll(granted);
        }
    }

    private void migrate() throws Exception {
        run(Files.readString(MIGRATION).replace("manacommunity.", schema + "."));
    }

    private void role(long id, String name, Long communityId, String... permissions) throws SQLException {
        run("INSERT INTO " + schema + ".roles (id, name, community_id) VALUES (" + id + ", '" + name + "', " + communityId + ")");
        for (String permission : permissions) {
            run("INSERT INTO " + schema + ".role_permissions (role, role_id, permission_key) VALUES ('" + name + "', " + id
                    + ", '" + permission + "')");
        }
    }

    private Set<String> permissionsOf(long roleId) throws SQLException {
        Set<String> found = new TreeSet<>();
        try (var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT permission_key FROM " + schema + ".role_permissions WHERE user_id IS NULL AND role_id = " + roleId)) {
            while (rows.next()) found.add(rows.getString(1));
        }
        return found;
    }

    private long count(String where) throws SQLException {
        try (var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT COUNT(*) FROM " + schema + ".role_permissions WHERE " + where)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private void run(String statement) throws SQLException {
        try (var sql = connection.createStatement()) {
            sql.execute(statement);
        }
    }
}
