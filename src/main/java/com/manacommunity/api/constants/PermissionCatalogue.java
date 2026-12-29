package com.manacommunity.api.constants;

import com.manacommunity.api.constants.permissions.CommsPermissions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.manacommunity.api.constants.ModuleConstants.*;

/**
 * Every permission a role can be given, by module. Every portal's role pages read this list, so a permission is
 * added here once. PermissionCatalogueTest fails when the server checks a permission that is missing here.
 */
public final class PermissionCatalogue {

    private PermissionCatalogue() {}

    /** What a permission lets its holder do. EDIT covers permissions that both create and change, such as "Manage". */
    public enum Action { VIEW, CREATE, EDIT, DELETE, APPROVE }

    public record Permission(String key, String subject, Action action) {}

    public record Module(String key, String label, List<Permission> permissions) {}

    /** Permissions that are not in the module constant classes: used by a screen, or checked by an endpoint. */
    private static final Map<String, List<String>> OTHERS = Map.ofEntries(
            Map.entry(MODULE_ADMIN_HUB, List.of("View Admin Dashboard", "Manage Admin", "Manage Privacy")),
            Map.entry(MODULE_NOTICES, CommsPermissions.ALL),
            Map.entry(MODULE_FINANCE_MGMT, List.of("Manage Finance", "Manage Treasury", "View Financial Statements",
                    "Export Accounting")),
            Map.entry(MODULE_PAYMENTS, List.of("View Maintenance Dues", "Pay Maintenance Dues", "Manage Billing")),
            Map.entry(MODULE_VISITORS, List.of("View Gate")),
            Map.entry(MODULE_SAFETY, List.of("View Safety", "Manage Safety Devices")),
            Map.entry(MODULE_EMERGENCY, List.of("View Emergency", "Trigger SOS", "Manage Emergency")),
            Map.entry(MODULE_BOOKINGS, List.of("Manage Resource Booking")),
            Map.entry(MODULE_EVENTS, List.of("Delete Event", "Manage Event Admin Dashboard",
                    "Manage Event User Dashboard")),
            Map.entry(MODULE_MARKETPLACE, List.of("Manage Categories")),
            Map.entry(MODULE_GROUP_BUYING, List.of("View Group Buying", "Join Group Deal", "Manage Group Buying")),
            Map.entry(MODULE_TRIPS, List.of("View Trips", "Create Trip", "Book Trip")),
            Map.entry(MODULE_DISCOVER, List.of("View Discover")),
            Map.entry(MODULE_INSURANCE, List.of("View Insurance", "Manage Insurance")),
            Map.entry(MODULE_EDUCATION, List.of("View Education", "Manage Education")),
            Map.entry(MODULE_HRM, List.of("View HRM", "Manage HRM", "Manage HR Employees", "Manage HR Attendance",
                    "Manage HR Leaves", "Manage HR Shifts", "Manage HR Settings", "View HR Reports")),
            Map.entry(MODULE_SERVICE_PLATFORM, List.of("Manage Vehicle Care")),
            Map.entry(MODULE_HOME_SERVICES, List.of("Create Home Service Booking", "Cancel Home Service Booking",
                    "Manage Home Help", "View Worker Profile", "View Worker Contact", "Verify Worker",
                    "View Worker Document", "Manage Service Category", "Manage Service Package", "Manage Attendance",
                    "View Home Service Payment", "View Home Service Reviews", "Create Home Service Report",
                    "View Home Service History", "Export Home Service Data")));

    /** Belongs to the platform, not to a society's roles. */
    private static final Set<String> PLATFORM_ONLY = Set.of("Manage Communities");

    /** First words that are not plainly one of the actions; anything else that is not listed here is EDIT. */
    private static final Map<String, Action> VERBS = Map.ofEntries(
            Map.entry("View", Action.VIEW), Map.entry("Export", Action.VIEW),
            Map.entry("Create", Action.CREATE), Map.entry("Book", Action.CREATE), Map.entry("Join", Action.CREATE),
            Map.entry("Register", Action.CREATE), Map.entry("Apply", Action.CREATE), Map.entry("Vote", Action.CREATE),
            Map.entry("Rate", Action.CREATE), Map.entry("Comment", Action.CREATE), Map.entry("Send", Action.CREATE),
            Map.entry("Trigger", Action.CREATE), Map.entry("Pay", Action.CREATE), Map.entry("Log", Action.CREATE),
            Map.entry("Bulk", Action.CREATE), Map.entry("Review", Action.CREATE),
            Map.entry("Create/Edit", Action.EDIT), Map.entry("Edit", Action.EDIT), Map.entry("Manage", Action.EDIT),
            Map.entry("Admin", Action.EDIT), Map.entry("Setup", Action.EDIT), Map.entry("Process", Action.EDIT),
            Map.entry("Publish", Action.EDIT),
            Map.entry("Delete", Action.DELETE), Map.entry("Cancel", Action.DELETE),
            Map.entry("Approve", Action.APPROVE), Map.entry("Verify", Action.APPROVE));

    public static final List<Module> MODULES = build();

    private static final Set<String> KEYS = MODULES.stream().flatMap(m -> m.permissions().stream())
            .map(Permission::key).collect(Collectors.toUnmodifiableSet());

    public static boolean contains(String permissionKey) {
        return KEYS.contains(permissionKey);
    }

    private static List<Module> build() {
        Map<String, Set<String>> keysByModule = new LinkedHashMap<>();
        // The master list keeps the order the constants are written in.
        PermissionConstants.ALL_PERMISSIONS.forEach(key -> add(keysByModule, PERMISSION_TO_MODULE.get(key), key));
        PERMISSION_TO_MODULE.keySet().stream().sorted().forEach(key -> add(keysByModule, PERMISSION_TO_MODULE.get(key), key));
        OTHERS.forEach((module, keys) -> keys.forEach(key -> add(keysByModule, module, key)));

        List<Module> modules = new ArrayList<>();
        keysByModule.forEach((module, keys) -> modules.add(new Module(module, labelOf(module),
                keys.stream().map(PermissionCatalogue::describe).toList())));
        modules.sort(Comparator.comparingInt(m -> orderOf(m.key())));
        return List.copyOf(modules);
    }

    private static void add(Map<String, Set<String>> keysByModule, String module, String key) {
        if (PLATFORM_ONLY.contains(key)) {
            return;
        }
        boolean placed = keysByModule.values().stream().anyMatch(keys -> keys.contains(key));
        if (!placed) {
            keysByModule.computeIfAbsent(module == null ? MODULE_ADMIN_HUB : module, m -> new LinkedHashSet<>()).add(key);
        }
    }

    private static Permission describe(String key) {
        int space = key.indexOf(' ');
        String verb = space < 0 ? key : key.substring(0, space);
        Action action = VERBS.getOrDefault(verb, Action.EDIT);
        String subject = space < 0 || !VERBS.containsKey(verb) || "Bulk".equals(verb) ? key : key.substring(space + 1);
        return new Permission(key, subject, action);
    }

    private static String labelOf(String module) {
        ModuleCatalogDef definition = CATALOG_BY_KEY.get(module);
        return definition == null ? module : definition.label();
    }

    private static int orderOf(String module) {
        ModuleCatalogDef definition = CATALOG_BY_KEY.get(module);
        return definition == null ? Integer.MAX_VALUE : definition.sortOrder();
    }
}
