package com.manacommunity.api.rbac.presets;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Ready-made roles a society can switch on: a view-only admin, an auditor and a utility manager for communications.
 * Each is built from the permissions that exist, so a new "View ..." permission is picked up the next time the
 * preset is installed.
 */
@Service
@RequiredArgsConstructor
public class RolePresetService {

    private static final List<String> ACCOUNTING_WORDS = List.of("finance", "expense", "billing", "audit", "account",
            "ledger", "budget", "invoice", "report", "tax", "gst", "tds", "payment", "dues", "receipt");
    private static final List<String> COMMUNICATION_WORDS = List.of("notice", "announce", "poll", "survey", "broadcast",
            "message", "communication", "meeting", "newsletter", "email", "sms");

    public record Preset(String name, String description) {
    }

    public record Installed(String name, List<String> permissions) {
    }

    private final RolePermissionService rolePermissions;

    public static final Map<String, Preset> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put(ReadOnlyPolicy.VIEW_ONLY_ADMIN, new Preset(ReadOnlyPolicy.VIEW_ONLY_ADMIN,
                "Can look at everything the society's modules show, but cannot change or download anything."));
        PRESETS.put(ReadOnlyPolicy.AUDITOR, new Preset(ReadOnlyPolicy.AUDITOR,
                "Read-only access to accounting and audit records; can download accounting files, nothing else."));
        PRESETS.put("UTILITY_MANAGER", new Preset("UTILITY_MANAGER",
                "Runs communications: notices, announcements, polls, surveys, broadcasts and meetings."));
    }

    public List<Preset> list() {
        return new ArrayList<>(PRESETS.values());
    }

    public static Predicate<String> selector(String preset) {
        return switch (preset) {
            case ReadOnlyPolicy.VIEW_ONLY_ADMIN -> key -> isView(key);
            case ReadOnlyPolicy.AUDITOR -> key -> isView(key) && mentions(key, ACCOUNTING_WORDS);
            case "UTILITY_MANAGER" -> key -> (isView(key) || isCreateOrManage(key)) && mentions(key, COMMUNICATION_WORDS);
            default -> throw new InvalidInputException("There is no role preset called " + preset + ".");
        };
    }

    /** The permissions the preset carries, drawn from those in use in this society and in the global template. */
    public List<String> permissionsFor(String preset, Long communityId) {
        Predicate<String> wanted = selector(preset);
        Set<String> known = new TreeSet<>();
        collect(known, rolePermissions.getAllRolePermissions(communityId));
        if (communityId != null) {
            collect(known, rolePermissions.getAllRolePermissions(null));
        }
        return known.stream().filter(wanted).toList();
    }

    /** Creates or refreshes the role in the society (or the global template for a platform admin). */
    public Installed install(String preset, Long communityId) {
        String name = preset == null ? "" : preset.trim().toUpperCase(Locale.ROOT);
        if (!PRESETS.containsKey(name)) {
            throw new InvalidInputException("There is no role preset called " + preset + ".");
        }
        List<String> permissions = permissionsFor(name, communityId);
        if (permissions.isEmpty()) {
            throw new InvalidInputException("There are no permissions to build this role from yet.");
        }
        rolePermissions.updateRolePermissions(name, communityId, permissions);
        return new Installed(name, permissions);
    }

    private static void collect(Set<String> into, Map<String, List<String>> byRole) {
        if (byRole != null) {
            byRole.values().forEach(keys -> into.addAll(keys));
        }
    }

    private static boolean isView(String key) {
        return key != null && key.trim().toLowerCase(Locale.ROOT).startsWith("view");
    }

    private static boolean isCreateOrManage(String key) {
        String lower = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("create") || lower.startsWith("manage") || lower.startsWith("edit")
                || lower.startsWith("send") || lower.startsWith("publish");
    }

    private static boolean mentions(String key, List<String> words) {
        String lower = key == null ? "" : key.toLowerCase(Locale.ROOT);
        return words.stream().anyMatch(lower::contains);
    }
}
