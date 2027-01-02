package com.manacommunity.api.rbac;

import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.constants.permissions.SportsPermissions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs V808 on the tables of {@link RoleTables}.
 */
class TicketAndSportsPermissionGrantMigrationTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V808__grant_ticket_and_sports_permissions.sql");
    private static final String[] NEW_SPORTS = {
            "View Sports Analytics", "Create/Edit Sports Analytics", "Delete Sports Analytics",
            "View Karate Classes", "Create/Edit Karate Classes", "Delete Karate Classes",
            "View Fan Picks", "Manage Fan Picks"};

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
    void membersOnTheSharedRoleCanRaiseTickets() throws Exception {
        tables.role(1, "MEMBER", null, "View Tickets", "View Feed");
        tables.role(2, "MEMBER", 2L, "View Tickets", "Create Ticket");

        migrate();

        assertThat(tables.permissionsOf(1)).containsExactlyInAnyOrder("View Tickets", "View Feed", "Create Ticket");
        assertThat(tables.permissionsOf(2)).containsExactlyInAnyOrder("View Tickets", "Create Ticket");
    }

    @Test
    void sportsAdministratorsReceiveTheNewerSportsPermissions() throws Exception {
        tables.role(1, "SPORTS_ADMIN", 1L, "View Sports Main", "Create/Edit Sports Main", "Delete Sports Main");

        migrate();

        assertThat(tables.permissionsOf(1)).hasSize(11).contains(NEW_SPORTS);
        assertThat(SportsPermissions.ALL).containsAll(tables.permissionsOf(1));
        assertThat(PermissionConstants.getPermissionsForRole("MEMBER")).contains("Create Ticket");
    }

    @Test
    void aRoleLimitedToViewingStaysLimited() throws Exception {
        tables.role(1, "SPORTS_ADMIN", 1L, "View Sports Main");
        tables.role(2, "MEMBER", 1L, "View Feed");

        migrate();

        assertThat(tables.permissionsOf(1)).containsExactlyInAnyOrder(
                "View Sports Main", "View Sports Analytics", "View Karate Classes", "View Fan Picks");
        assertThat(tables.permissionsOf(2)).containsExactly("View Feed");
    }

    @Test
    void otherRolesEmptyRolesAndPersonalListsAreUntouched() throws Exception {
        tables.role(1, "USER", 1L, "View Tickets", "View Sports Main");
        tables.role(2, "MEMBER", 1L);
        tables.run("INSERT INTO role_permissions (role, role_id, permission_key, user_id) VALUES ('MEMBER', 2, 'View Tickets', 77)");

        migrate();
        migrate();

        assertThat(tables.permissionsOf(1)).containsExactlyInAnyOrder("View Tickets", "View Sports Main");
        assertThat(tables.permissionsOf(2)).isEmpty();
        assertThat(tables.count("user_id = 77")).isEqualTo(1);
    }

    private void migrate() throws Exception {
        tables.migrate(Files.readString(MIGRATION));
    }
}
