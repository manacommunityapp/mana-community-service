package com.manacommunity.api.unit.service;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.PermissionCatalogue;
import com.manacommunity.api.constants.PermissionCatalogue.Action;
import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.constants.permissions.HealthPermissions;
import com.manacommunity.api.security.AccessRules;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionCatalogueTest {

    /** Checked by endpoints, but on purpose not offered: catch-all or old spellings of an admin, and platform rights. */
    private static final Set<String> NOT_OFFERED = Set.of("Admin", "Finance Admin", "SUPER_ADMIN", "VIEW_ADMIN",
            "MANAGE_COMMUNITY_SETTINGS", "Manage Communities");

    private static final Pattern CHECK = Pattern.compile("has(?:Any)?Authority\\(([^)]*)\\)");
    private static final Pattern NAME = Pattern.compile("'([^'\"]+)'");

    private static List<PermissionCatalogue.Permission> all() {
        return PermissionCatalogue.MODULES.stream().flatMap(m -> m.permissions().stream()).toList();
    }

    @Test
    void everyPermissionAnEndpointChecksCanBeGranted() throws IOException {
        Set<String> missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/manacommunity/api"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher check = CHECK.matcher(Files.readString(file));
                while (check.find()) {
                    Matcher name = NAME.matcher(check.group(1));
                    while (name.find()) {
                        String key = name.group(1);
                        if (!key.startsWith("ROLE_") && !NOT_OFFERED.contains(key) && !PermissionCatalogue.contains(key)) {
                            missing.add(key + " in " + file.getFileName());
                        }
                    }
                }
            }
        }
        assertThat(missing).isEmpty();
    }

    @Test
    void everyKnownPermissionIsListedOnceAndNoneIsARole() {
        List<String> keys = all().stream().map(PermissionCatalogue.Permission::key).toList();

        assertThat(keys).doesNotHaveDuplicates().noneMatch(AccessRules::namesARole);
        assertThat(PermissionConstants.ALL_PERMISSIONS).filteredOn(k -> !NOT_OFFERED.contains(k)).isSubsetOf(keys);
        assertThat(keys).doesNotContainAnyElementsOf(NOT_OFFERED);
    }

    @Test
    void actionsAndSubjectsComeFromTheName() {
        assertThat(all()).contains(
                new PermissionCatalogue.Permission("View Visitors", "Visitors", Action.VIEW),
                new PermissionCatalogue.Permission("Delete Notice", "Notice", Action.DELETE),
                new PermissionCatalogue.Permission("Approve Bookings", "Bookings", Action.APPROVE),
                new PermissionCatalogue.Permission("Manage Finance", "Finance", Action.EDIT),
                new PermissionCatalogue.Permission("Bulk Upload", "Bulk Upload", Action.CREATE));
    }

    @Test
    void healthcarePermissionsAreOfferedButNoBuiltInRoleStartsWithThem() {
        assertThat(HealthPermissions.ALL).allMatch(PermissionCatalogue::contains)
                .allMatch(key -> ModuleConstants.MODULE_HEALTH.equals(ModuleConstants.getModuleForPermission(key)))
                .noneMatch(PermissionConstants.ALL_PERMISSIONS::contains);
    }
}
