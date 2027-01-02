package com.manacommunity.api.rbac;

import com.manacommunity.api.constants.PermissionConstants;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A role with no saved permissions uses the shared or built-in list, and many communities hold such roles. One saved row
 * replaces that whole list, so a migration that grants a permission must skip them, as V807 does.
 */
class GrantsSkipEmptyRolesTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");
    /** Earlier grants do not skip empty roles. They have already run, and a released migration must not change. */
    private static final int FIRST_CHECKED = 807;
    private static final Pattern VERSION = Pattern.compile("^V(\\d+).*__.+\\.sql$");
    private static final Pattern GRANT = Pattern.compile(
            "INSERT\\s+INTO\\s+(?:manacommunity\\.)?role_permissions\\b[^;]*;", Pattern.CASE_INSENSITIVE);

    @Test
    void grantsLeaveRolesWithNothingSavedAlone() throws Exception {
        Map<String, Set<String>> problems = new TreeMap<>();
        int checked = 0;

        try (var files = Files.list(MIGRATIONS)) {
            for (Path file : files.toList()) {
                Matcher version = VERSION.matcher(file.getFileName().toString());
                if (!version.matches()) continue;
                if (Integer.parseInt(version.group(1)) < FIRST_CHECKED) continue;
                List<String> grants = grantsIn(Files.readString(file));
                if (grants.isEmpty()) continue;
                checked++;
                Set<String> filled = emptyRolesFilledBy(grants);
                if (!filled.isEmpty()) problems.put(file.getFileName().toString(), filled);
            }
        }

        assertThat(checked).as("grant migrations found").isGreaterThanOrEqualTo(2);
        assertThat(problems).as("these grants would replace the whole permission list of roles with nothing saved; "
                + "only grant where the role already holds a related permission, as V807 does").isEmpty();
    }

    @Test
    void anUnguardedGrantIsCaught() throws Exception {
        List<String> grants = grantsIn(Files.readString(MIGRATIONS.resolve("V784__grant_manage_worker_permission.sql")));

        assertThat(grants).hasSize(1);
        assertThat(emptyRolesFilledBy(grants)).contains("ADMIN", "FACILITY_MANAGER");
    }

    private static List<String> grantsIn(String sql) {
        Matcher grant = GRANT.matcher(sql.replaceAll("--[^\\n]*", ""));
        List<String> found = new ArrayList<>();
        while (grant.find()) found.add(grant.group());
        return found;
    }

    private static Set<String> emptyRolesFilledBy(List<String> grants) throws Exception {
        try (RoleTables tables = new RoleTables()) {
            long id = 0;
            for (String role : PermissionConstants.ROLE_TO_PERMISSIONS.keySet()) {
                tables.role(++id, role, 1L);
                tables.role(++id, role, null);
            }
            for (String grant : grants) tables.migrate(grant);
            return tables.strings("SELECT role FROM role_permissions");
        }
    }
}
