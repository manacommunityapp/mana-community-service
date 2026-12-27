package com.manacommunity.api.controller;

import com.manacommunity.api.dto.SystemLogResponse;
import com.manacommunity.api.dto.SystemStatsResponse;
import com.manacommunity.api.service.SystemLogService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class SystemLogController {

    private static final Logger AUDIT = LoggerFactory.getLogger("SECURITY_AUDIT");

    private final SystemLogService systemLogService;

    /**
     * GET /api/admin/logs?lines=200&level=ERROR&search=keyword&logType=APPLICATION
     * Supported logType values: APPLICATION (default), ERROR, SECURITY, AUDIT, FRONTEND, etc.
     * Restricted strictly to SUPER_ADMIN; sensitive fields are masked before return.
     */
    @GetMapping("/logs")
    public ResponseEntity<SystemLogResponse> getLogs(
            @RequestParam(defaultValue = "200") int lines,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "APPLICATION") String logType,
            @RequestParam(defaultValue = "false") boolean export,
            @AuthenticationPrincipal UserPrincipal principal) {
        String actor = principal != null ? principal.getUsername() : "super-admin";
        if (export) {
            AUDIT.info("action=PLATFORM_LOG_EXPORT actor={} logType={} level={} lines={} hasSearch={} at={}",
                    actor, logType, level != null ? level : "ALL", lines, search != null && !search.isBlank(), Instant.now());
        } else {
            AUDIT.info("action=PLATFORM_LOG_VIEW actor={} logType={} level={} lines={}",
                    actor, logType, level != null ? level : "ALL", lines);
        }
        return ResponseEntity.ok(systemLogService.getLogTail(lines, level, search, logType));
    }

    @PostMapping("/logs/export-audit")
    public ResponseEntity<Map<String, Object>> recordExportAudit(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        String actor = principal != null ? principal.getUsername() : "super-admin";
        String logType = String.valueOf(body.getOrDefault("logType", "APPLICATION"));
        Object lineCount = body.getOrDefault("lineCount", 0);
        Instant at = Instant.now();
        AUDIT.info("action=PLATFORM_LOG_EXPORT_CLIENT actor={} logType={} lineCount={} at={}",
                actor, logType, lineCount, at);
        return ResponseEntity.ok(Map.of("recorded", true, "actor", actor, "logType", logType, "at", at.toString()));
    }

    @GetMapping("/log-types")
    public ResponseEntity<java.util.List<String>> getLogTypes() {
        return ResponseEntity.ok(systemLogService.getAvailableLogTypes());
    }

    @GetMapping("/system-stats")
    public ResponseEntity<SystemStatsResponse> getSystemStats() {
        return ResponseEntity.ok(systemLogService.getSystemStats());
    }
}
