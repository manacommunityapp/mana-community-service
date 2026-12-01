package com.manacommunity.api.automation.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * Community automation engine — rules, delayed task queue, and execution logs.
 * Used by admin panels to configure automated actions (reminders, escalations, etc.).
 */
@RestController
@RequestMapping("/api/automation")
@RequiredArgsConstructor
public class AutomationController {

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> getMetrics(
            @RequestParam(required = false) Long communityId) {
        throw unavailable();
    }

    // ── Rules ─────────────────────────────────────────────────────────────────

    @GetMapping("/rules")
    public ResponseEntity<List<Map<String, Object>>> getRules(
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) Long communityId) {
        throw unavailable();
    }

    @PostMapping("/rules")
    public ResponseEntity<Map<String, Object>> createRule(@RequestBody Map<String, Object> body) {
        throw unavailable();
    }

    @PutMapping("/rules/{id}")
    public ResponseEntity<Map<String, Object>> updateRule(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body) {
        throw unavailable();
    }

    @DeleteMapping("/rules/{id}")
    public ResponseEntity<Map<String, Object>> deleteRule(@PathVariable Long id) {
        throw unavailable();
    }

    // ── Delayed tasks ─────────────────────────────────────────────────────────

    @GetMapping("/delayed-tasks")
    public ResponseEntity<List<Map<String, Object>>> getPendingDelayedTasks(
            @RequestParam(required = false) Long communityId) {
        throw unavailable();
    }

    // ── Execution logs ────────────────────────────────────────────────────────

    @GetMapping("/logs")
    public ResponseEntity<List<Map<String, Object>>> getLogs(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Long ruleId) {
        throw unavailable();
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Automation rule persistence and execution services are not configured");
    }
}
