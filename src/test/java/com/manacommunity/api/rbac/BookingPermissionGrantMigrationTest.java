package com.manacommunity.api.rbac;

import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.constants.permissions.AmenityPermissions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs V807 on the tables of {@link RoleTables}.
 */
class BookingPermissionGrantMigrationTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V807__grant_booking_and_visitor_pass_permissions.sql");

    private RoleTables tables;

    @BeforeEach
    void createTables() throws Exception {
        tables = new RoleTables();
    }

    @AfterEach
    void dropTables() throws Exception {
        if (tables != null) tables.close();
    }

    @Test
    void residentsOfAnOlderCommunityCanBookAndCreateVisitorPasses() throws Exception {
        tables.role(1, "USER", 2L, "View Amenities", "View Visitors", "View Feed");
        tables.role(2, "MEMBER", 2L, "View Amenities", "View Visitors");

        migrate();

        assertThat(tables.permissionsOf(1)).containsExactlyInAnyOrder(
                "View Amenities", "View Visitors", "View Feed", "View Resource Booking", "Create Visitor Pass");
        assertThat(tables.permissionsOf(2)).contains("View Resource Booking", "Create Visitor Pass");
    }

    @Test
    void administratorsReceiveEveryFacilityPermission() throws Exception {
        tables.role(1, "ADMIN", 2L, "View Amenities", "Book Amenity", "Manage Amenities");
        tables.role(2, "COMMUNITY_ADMIN", 2L, "View Amenities", "Book Amenity", "Manage Amenities");
        tables.role(3, "BOOKINGS_ADMIN", 2L, "View Amenities", "Book Amenity", "Manage Amenities");

        migrate();

        for (long id = 1; id <= 3; id++) {
            assertThat(tables.permissionsOf(id)).containsExactlyInAnyOrderElementsOf(AmenityPermissions.ALL);
        }
    }

    @Test
    void aRoleWithNothingSavedKeepsItsBuiltInPermissions() throws Exception {
        tables.role(1, "USER", 2L);
        tables.role(2, "ADMIN", 2L);

        migrate();

        assertThat(tables.permissionsOf(1)).isEmpty();
        assertThat(tables.permissionsOf(2)).isEmpty();
    }

    @Test
    void aFeatureTheCommunityTookAwayStaysAway() throws Exception {
        tables.role(1, "USER", 2L, "View Feed", "View Visitors");
        tables.role(2, "ADMIN", 2L, "View Amenities");

        migrate();

        assertThat(tables.permissionsOf(1)).containsExactlyInAnyOrder("View Feed", "View Visitors", "Create Visitor Pass");
        assertThat(tables.permissionsOf(2)).containsExactly("View Amenities");
    }

    @Test
    void otherRolesAndPersonalListsAreUntouched() throws Exception {
        tables.role(1, "VENDOR", 2L, "View Amenities", "View Visitors", "Manage Amenities");
        tables.role(2, "USER", 2L);
        tables.run("INSERT INTO role_permissions (role, role_id, permission_key, user_id) "
                + "VALUES ('USER', 2, 'View Amenities', 77)");

        migrate();

        assertThat(tables.permissionsOf(1)).containsExactlyInAnyOrder("View Amenities", "View Visitors", "Manage Amenities");
        assertThat(tables.permissionsOf(2)).isEmpty();
        assertThat(tables.count("user_id = 77")).isEqualTo(1);
    }

    @Test
    void runningItAgainAddsNothing() throws Exception {
        tables.role(1, "USER", 2L, "View Amenities", "View Visitors", "View Resource Booking");
        tables.role(2, "user", null, "View Amenities");

        migrate();
        long once = tables.count("TRUE");
        migrate();

        assertThat(tables.count("TRUE")).isEqualTo(once).isEqualTo(6);
        assertThat(tables.permissionsOf(2)).containsExactlyInAnyOrder("View Amenities", "View Resource Booking");
    }

    @Test
    void onlyGrantsWhatNewCommunitiesGetByDefault() throws Exception {
        List<String> roles = List.of("USER", "MEMBER", "ADMIN", "COMMUNITY_ADMIN", "BOOKINGS_ADMIN");
        for (int i = 0; i < roles.size(); i++) {
            tables.role(i + 1, roles.get(i), 2L, "View Amenities", "View Visitors", "Manage Amenities");
        }

        migrate();

        for (int i = 0; i < roles.size(); i++) {
            Set<String> granted = tables.permissionsOf(i + 1);
            granted.removeAll(Set.of("View Amenities", "View Visitors", "Manage Amenities"));
            assertThat(PermissionConstants.getPermissionsForRole(roles.get(i))).as(roles.get(i)).containsAll(granted);
        }
    }

    private void migrate() throws Exception {
        tables.migrate(Files.readString(MIGRATION));
    }
}
