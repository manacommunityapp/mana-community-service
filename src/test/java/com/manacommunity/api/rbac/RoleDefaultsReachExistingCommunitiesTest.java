package com.manacommunity.api.rbac;

import com.manacommunity.api.service.impl.CommunityRoleInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A community's roles are saved once, when it is created. A permission added to a role's defaults afterwards reaches
 * new communities only, unless a migration grants it to the saved roles too. This fails when that migration is missing.
 */
class RoleDefaultsReachExistingCommunitiesTest {

    private static final Path BASELINE = Path.of("src/test/resources/rbac/role-defaults-baseline.txt");
    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    @Test
    void everyNewDefaultPermissionHasAGrantForExistingCommunities() throws Exception {
        Map<String, Set<String>> baseline = baseline();
        List<String> grants = grantMigrations();
        List<String> problems = new ArrayList<>();

        defaults().forEach((role, permissions) -> {
            Set<String> known = baseline.get(role);
            if (known == null) {
                problems.add(role + " is new: add a line with its permissions to " + BASELINE);
                return;
            }
            permissions.stream()
                    .filter(permission -> !known.contains(permission))
                    .filter(permission -> grants.stream().noneMatch(sql -> grants(sql, role, permission)))
                    .forEach(permission -> problems.add(role + " now has '" + permission
                            + "' by default, but no migration grants it to existing communities (see V807)"));
        });

        assertThat(problems).isEmpty();
    }

    @Test
    void aGrantMustNameBothTheRoleAndThePermission() {
        String sql = "INSERT INTO role_permissions ... ('USER', 'View Resource Booking')";

        assertThat(grants(sql, "USER", "View Resource Booking")).isTrue();
        assertThat(grants(sql, "MEMBER", "View Resource Booking")).isFalse();
        assertThat(grants(sql, "USER", "View Resource")).isFalse();
    }

    private static boolean grants(String sql, String role, String permission) {
        return sql.contains("'" + role + "'") && sql.contains("'" + permission.replace("'", "''") + "'");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<String>> defaults() {
        return new TreeMap<>((Map<String, List<String>>)
                ReflectionTestUtils.getField(CommunityRoleInitializer.class, "ROLE_PERMISSIONS_MAP"));
    }

    private static Map<String, Set<String>> baseline() throws Exception {
        Map<String, Set<String>> byRole = new TreeMap<>();
        for (String line : Files.readAllLines(BASELINE)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("=", 2);
            byRole.put(parts[0], new TreeSet<>(Arrays.asList(parts[1].split("\\|"))));
        }
        return byRole;
    }

    private static List<String> grantMigrations() throws Exception {
        List<String> found = new ArrayList<>();
        try (var files = Files.list(MIGRATIONS)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".sql")).toList()) {
                String sql = Files.readString(file);
                if (sql.contains("role_permissions")) found.add(sql);
            }
        }
        return found;
    }
}
