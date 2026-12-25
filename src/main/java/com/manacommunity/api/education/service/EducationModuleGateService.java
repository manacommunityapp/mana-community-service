package com.manacommunity.api.education.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Module-Level SaaS Feature Gating for Mana Education ERP.
 * Evaluates an institution's active subscription plan modules (FREE_PILOT / STANDARD / CAMPUS_PRO)
 * layered with per-institution {@code module_overrides} (V631).
 */
@Service
@RequiredArgsConstructor
public class EducationModuleGateService {
    public static final List<String> ALL_MODULES = List.of(
            "ADMIN", "STUDENTS", "ATTENDANCE", "TIMETABLE", "FEES", "DASHBOARDS", "NOTIFICATIONS",
            "DIARY", "MICROSITE", "BRANDING", "EXAMS", "LMS", "OBE", "REPORT_CARDS", "HOLISTIC_PROGRESS", "CERTIFICATES",
            "LIBRARY", "HOSTEL", "TRANSPORT", "PARENT_GROUPS", "SURVEYS", "EVENTS_BRIDGE", "SPORTS_BRIDGE",
            "GALLERY", "PAYROLL", "RFID_DEVICES", "CCTV_BRIDGE", "ANALYTICS", "MANA_BUDDY",
            "ALUMNI", "PLACEMENTS", "SPORTS_LEAGUES", "MARKETPLACE", "SCHOLARSHIPS", "NETWORK",
            "DISCIPLINE", "PTM", "COMPLAINTS", "REPORTS", "ATTENDANCE_APPROVALS",
            "LIBRARY_PLUS", "HOSTEL_PLUS", "TRANSPORT_PLUS", "HEALTH", "ADMISSIONS_PLUS", "PROCUREMENT", "ASSETS",
            "HOUSES", "DOCUMENTS_PLUS", "HR_BRIDGE", "RECOVERY_CENTRE"
    );

    private static final List<String> FREE_PILOT_DEFAULTS = List.of(
            "ADMIN", "STUDENTS", "ATTENDANCE", "TIMETABLE", "FEES", "DASHBOARDS", "NOTIFICATIONS", "DIARY", "MICROSITE"
    );

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    @Value("${app.education.saas.strict-gating:false}")
    private boolean strictGating = false;

    @Transactional(readOnly = true)
    public Map<String, Object> resolvedModules(long institutionId, long communityId) {
        String planCode = "FREE_PILOT";
        String planName = "Pilot Starter";
        String status = "ACTIVE";
        Set<String> enabled = new LinkedHashSet<>(FREE_PILOT_DEFAULTS);
        Map<String, Boolean> overrides = new LinkedHashMap<>();

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT s.plan_code, s.status, s.module_overrides::text AS overrides_json,
                       p.name AS plan_name, p.modules::text AS modules_json
                FROM manacommunity.education_institution_subscriptions s
                JOIN manacommunity.education_subscription_plans p ON p.code = s.plan_code
                WHERE s.institution_id = ? AND s.community_id = ?
                """, institutionId, communityId);

        if (!rows.isEmpty()) {
            Map<String, Object> row = rows.get(0);
            planCode = Objects.toString(row.get("plan_code"), "FREE_PILOT");
            planName = Objects.toString(row.get("plan_name"), "Pilot Starter");
            status = Objects.toString(row.get("status"), "ACTIVE");
            enabled.clear();
            List<String> planModules = parseStringList(row.get("modules_json"));
            if (planModules.contains("ALL_ERP")) {
                enabled.addAll(ALL_MODULES);
            } else {
                enabled.addAll(planModules);
            }
            overrides.putAll(parseOverrides(row.get("overrides_json")));
            for (Map.Entry<String, Boolean> e : overrides.entrySet()) {
                String mod = e.getKey().toUpperCase(Locale.ROOT);
                if (Boolean.TRUE.equals(e.getValue())) enabled.add(mod);
                else if (Boolean.FALSE.equals(e.getValue())) enabled.remove(mod);
            }
        }

        // Tier 1: Platform-wide module availability catalog (graceful fallback when table not seeded in lightweight test DBs)
        Set<String> platformDisabled = loadPlatformDisabledModules();
        Set<String> planIncluded = new LinkedHashSet<>(enabled);
        enabled.removeAll(platformDisabled);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("institutionId", institutionId);
        out.put("planCode", planCode);
        out.put("planName", planName);
        out.put("status", status);
        out.put("strictGating", strictGating);
        out.put("enabledModules", new ArrayList<>(enabled));
        out.put("planModules", new ArrayList<>(planIncluded));
        out.put("platformDisabledModules", new ArrayList<>(platformDisabled));
        out.put("allModules", ALL_MODULES);
        out.put("moduleOverrides", overrides);
        return out;
    }

    private Set<String> loadPlatformDisabledModules() {
        try {
            List<String> disabled = jdbc.queryForList(
                    "SELECT module_code FROM manacommunity.education_platform_module_catalog WHERE platform_enabled = FALSE",
                    String.class);
            Set<String> out = new LinkedHashSet<>();
            for (String code : disabled) {
                if (code != null && !code.isBlank()) out.add(code.trim().toUpperCase(Locale.ROOT));
            }
            return out;
        } catch (Exception ignored) {
            return Set.of();
        }
    }

    @Transactional(readOnly = true)
    public boolean isModuleEnabled(long institutionId, long communityId, String moduleCode) {
        if (moduleCode == null || moduleCode.isBlank()) return true;
        Map<String, Object> state = resolvedModules(institutionId, communityId);
        @SuppressWarnings("unchecked")
        List<String> enabled = (List<String>) state.get("enabledModules");
        return enabled != null && enabled.contains(moduleCode.toUpperCase(Locale.ROOT));
    }

    /** Enforces 3-tier module-level SaaS entitlement: Platform -> Plan -> Institution override. */
    @Transactional(readOnly = true)
    public void requireModule(long institutionId, long communityId, String moduleCode) {
        String code = moduleCode.toUpperCase(Locale.ROOT);
        Map<String, Object> state = resolvedModules(institutionId, communityId);
        @SuppressWarnings("unchecked")
        List<String> platformDisabled = (List<String>) state.get("platformDisabledModules");
        if (platformDisabled != null && platformDisabled.contains(code)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Education module " + code + " is disabled at the platform level.");
        }
        @SuppressWarnings("unchecked")
        Map<String, Boolean> overrides = (Map<String, Boolean>) state.get("moduleOverrides");
        if (overrides != null && Boolean.FALSE.equals(overrides.get(code))) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Education module " + code + " is disabled for this institution.");
        }
        if (!strictGating) return;
        @SuppressWarnings("unchecked")
        List<String> enabled = (List<String>) state.get("enabledModules");
        if (enabled == null || !enabled.contains(code)) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Education module " + code + " requires upgrading from plan " + state.get("planCode") + ".");
        }
    }

    @Transactional
    public Map<String, Object> updateOverrides(UserPrincipal actor, long institutionId, long communityId, Map<String, Object> body) {
        Set<String> valid = new HashSet<>(ALL_MODULES);
        Map<String, Boolean> clean = new LinkedHashMap<>();
        Object raw = body.get("overrides") instanceof Map<?, ?> ? body.get("overrides") : body;
        if (raw instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() == null) continue;
                String k = entry.getKey().toString().trim().toUpperCase(Locale.ROOT);
                if (!valid.contains(k)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown education module: " + k);
                }
                if (entry.getValue() instanceof Boolean b) {
                    clean.put(k, b);
                }
            }
        }
        String json;
        try {
            json = mapper.writeValueAsString(clean);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid module overrides payload");
        }
        int updated = jdbc.update(
                "UPDATE manacommunity.education_institution_subscriptions SET module_overrides = ?::jsonb, updated_at = NOW() WHERE institution_id = ? AND community_id = ?",
                json, institutionId, communityId);
        if (updated == 0) {
            long uid = actor != null && actor.getId() != null ? actor.getId() : 1L;
            jdbc.update("""
                    INSERT INTO manacommunity.education_institution_subscriptions
                        (institution_id, community_id, plan_code, billing_cycle, status, price, max_students, max_branches, starts_on, renews_on, created_by, module_overrides)
                    VALUES (?, ?, 'FREE_PILOT', 'MONTHLY', 'ACTIVE', 0, 150, 1, CURRENT_DATE, CURRENT_DATE + 30, ?, ?::jsonb)
                    """, institutionId, communityId, uid, json);
        }
        return resolvedModules(institutionId, communityId);
    }

    private List<String> parseStringList(Object raw) {
        if (raw == null) return List.of();
        try {
            return mapper.readValue(raw.toString(), new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Map<String, Boolean> parseOverrides(Object raw) {
        if (raw == null || raw.toString().isBlank()) return Map.of();
        try {
            return mapper.readValue(raw.toString(), new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
