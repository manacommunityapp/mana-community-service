package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

/**
 * Shared Analytics Reports Centre API (`/api/v1/analytics/reports`).
 *
 * <p>Reuses {@link AnalyticsHubService} for authorization and tenant isolation, exports
 * formula-injection-sanitized CSV files, and tracks saved reports, schedules, and export
 * history in the {@code analytics} PostgreSQL schema.</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/analytics/reports")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class AnalyticsReportsController {

    private final AnalyticsHubService hubService;
    private final JdbcTemplate jdbc;

    public record ListResult<T>(boolean available, String message, List<T> items) {}

    public record SaveReportRequest(String name, String moduleKey, String pageKey, String filtersJson) {}

    public record ScheduleReportRequest(Long savedReportId, String frequency, String format, String recipientsCsv) {}

    @GetMapping("/saved")
    public ResponseEntity<ListResult<Map<String, Object>>> listSavedReports(@AuthenticationPrincipal UserPrincipal principal) {
        if (isSuperAdmin(principal)) {
            return queryList(
                    "SELECT id, community_id, name, module_key, page_key, created_by, created_at FROM analytics.saved_report ORDER BY created_at DESC LIMIT 100",
                    null, "Loaded saved reports", "analytics.saved_report unavailable (run migration 202612270202).");
        }
        Long cid = principal != null ? principal.getCommunityId() : null;
        if (cid == null) return ResponseEntity.ok(new ListResult<>(true, "No community selected", List.of()));
        return queryList(
                "SELECT id, community_id, name, module_key, page_key, created_by, created_at FROM analytics.saved_report WHERE community_id = ? ORDER BY created_at DESC LIMIT 100",
                new Object[]{cid}, "Loaded community saved reports", "analytics.saved_report unavailable.");
    }

    @PostMapping("/saved")
    public ResponseEntity<Map<String, Object>> saveReport(
            @RequestBody SaveReportRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (request.name() == null || request.name().isBlank()
                || request.moduleKey() == null || request.moduleKey().isBlank()
                || request.pageKey() == null || request.pageKey().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "name, moduleKey, and pageKey are required."));
        }
        String actor = actorOf(principal);
        Long cid = isSuperAdmin(principal) ? null : (principal != null ? principal.getCommunityId() : null);
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO analytics.saved_report (community_id, name, module_key, page_key, filters_json, created_by)
                    VALUES (?, ?, ?, ?, ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    cid, request.name().trim(), request.moduleKey().trim(), request.pageKey().trim(), request.filtersJson(), actor
            );
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id, "name", request.name().trim()));
        } catch (Exception e) {
            log.warn("Could not save analytics report: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "analytics.saved_report table unavailable."));
        }
    }

    @GetMapping("/schedules")
    public ResponseEntity<ListResult<Map<String, Object>>> listSchedules(@AuthenticationPrincipal UserPrincipal principal) {
        if (isSuperAdmin(principal)) {
            return queryList(
                    "SELECT id, saved_report_id, community_id, frequency, format, enabled, last_run_at, next_run_at, created_by FROM analytics.report_schedule ORDER BY created_at DESC LIMIT 100",
                    null, "Loaded report schedules", "analytics.report_schedule unavailable (run migration 202612270202).");
        }
        Long cid = principal != null ? principal.getCommunityId() : null;
        if (cid == null) return ResponseEntity.ok(new ListResult<>(true, "No community selected", List.of()));
        return queryList(
                "SELECT id, saved_report_id, community_id, frequency, format, enabled, last_run_at, next_run_at, created_by FROM analytics.report_schedule WHERE community_id = ? ORDER BY created_at DESC LIMIT 100",
                new Object[]{cid}, "Loaded community report schedules", "analytics.report_schedule unavailable.");
    }

    @PostMapping("/schedules")
    public ResponseEntity<Map<String, Object>> createSchedule(
            @RequestBody ScheduleReportRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        String freq = request.frequency() != null ? request.frequency().trim().toUpperCase(Locale.ROOT) : "";
        if (request.savedReportId() == null || !Set.of("DAILY", "WEEKLY", "MONTHLY", "QUARTERLY").contains(freq)) {
            return ResponseEntity.badRequest().body(Map.of("error", "savedReportId and valid frequency (DAILY/WEEKLY/MONTHLY/QUARTERLY) are required."));
        }
        String format = request.format() != null && Set.of("CSV", "EXCEL", "PDF").contains(request.format().toUpperCase(Locale.ROOT))
                ? request.format().toUpperCase(Locale.ROOT) : "CSV";
        Long cid = isSuperAdmin(principal) ? null : (principal != null ? principal.getCommunityId() : null);
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO analytics.report_schedule (saved_report_id, community_id, frequency, format, recipients_csv, created_by)
                    VALUES (?, ?, ?, ?, ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    request.savedReportId(), cid, freq, format, request.recipientsCsv(), actorOf(principal)
            );
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id, "frequency", freq, "format", format));
        } catch (Exception e) {
            log.warn("Could not create analytics schedule: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "analytics.report_schedule table unavailable."));
        }
    }

    @GetMapping("/exports")
    public ResponseEntity<ListResult<Map<String, Object>>> listExports(@AuthenticationPrincipal UserPrincipal principal) {
        if (isSuperAdmin(principal)) {
            return queryList(
                    "SELECT id, community_id, module_key, page_key, format, row_count, exported_by, exported_at FROM analytics.export_history ORDER BY exported_at DESC LIMIT 100",
                    null, "Loaded export history", "analytics.export_history unavailable (run migration 202612270202).");
        }
        Long cid = principal != null ? principal.getCommunityId() : null;
        if (cid == null) return ResponseEntity.ok(new ListResult<>(true, "No community selected", List.of()));
        return queryList(
                "SELECT id, community_id, module_key, page_key, format, row_count, exported_by, exported_at FROM analytics.export_history WHERE community_id = ? ORDER BY exported_at DESC LIMIT 100",
                new Object[]{cid}, "Loaded community export history", "analytics.export_history unavailable.");
    }

    @GetMapping("/{module}/{page}/export.csv")
    public ResponseEntity<byte[]> exportCsv(
            @PathVariable String module,
            @PathVariable String page,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        AnalyticsReport report = hubService.report(principal, module, page, from, to);
        StringBuilder csv = new StringBuilder();
        csv.append("section,key,label,value\n");
        int rowCount = 0;

        if (report.kpis() != null) {
            for (AnalyticsReport.Kpi kpi : report.kpis()) {
                csv.append(csvRow("KPI", kpi.key(), kpi.label(), kpi.value() != null ? String.valueOf(kpi.value()) : ""));
                rowCount++;
            }
        }
        if (report.attention() != null) {
            for (AnalyticsReport.Attention item : report.attention()) {
                csv.append(csvRow("ATTENTION", item.key(), item.label(), String.valueOf(item.count())));
                rowCount++;
            }
        }
        if (report.tables() != null) {
            for (AnalyticsReport.Table table : report.tables()) {
                for (Map<String, Object> row : table.rows()) {
                    csv.append(csvRow("TABLE:" + table.key(), "", table.title(), row.toString()));
                    rowCount++;
                }
            }
        }

        recordExport(principal, module, page, "CSV", rowCount);
        String filename = sanitizeFilename(module + "-" + page) + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Neutralizes spreadsheet formula injection (=, +, -, @, tab, CR) and quotes RFC-4180 cells. */
    static String csvCell(String raw) {
        if (raw == null) return "";
        String value = raw;
        if (!value.isEmpty()) {
            char first = value.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                value = "'" + value;
            }
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String csvRow(String section, String key, String label, String value) {
        return csvCell(section) + "," + csvCell(key) + "," + csvCell(label) + "," + csvCell(value) + "\n";
    }

    private static String sanitizeFilename(String name) {
        return name.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    private void recordExport(UserPrincipal principal, String module, String page, String format, int rowCount) {
        try {
            Long cid = isSuperAdmin(principal) ? null : (principal != null ? principal.getCommunityId() : null);
            jdbc.update(
                    "INSERT INTO analytics.export_history (community_id, module_key, page_key, format, row_count, exported_by) VALUES (?, ?, ?, ?, ?, ?)",
                    cid, module, page, format, rowCount, actorOf(principal));
        } catch (Exception e) {
            log.debug("analytics.export_history unavailable: {}", e.getMessage());
        }
    }

    private ResponseEntity<ListResult<Map<String, Object>>> queryList(
            String sql, Object[] args, String okMsg, String missingMsg) {
        try {
            List<Map<String, Object>> rows = args == null ? jdbc.queryForList(sql) : jdbc.queryForList(sql, args);
            return ResponseEntity.ok(new ListResult<>(true, okMsg, rows));
        } catch (Exception e) {
            log.debug("Analytics reports table query failed: {}", e.getMessage());
            return ResponseEntity.ok(new ListResult<>(false, missingMsg, List.of()));
        }
    }

    private static boolean isSuperAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()) || "SUPER_ADMIN".equals(a.getAuthority()));
    }

    private static String actorOf(UserPrincipal principal) {
        return principal != null ? principal.getUsername() : "unknown";
    }
}
