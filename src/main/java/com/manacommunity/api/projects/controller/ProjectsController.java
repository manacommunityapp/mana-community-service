package com.manacommunity.api.projects.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Project lifecycle routes are reserved until project and expense persistence exists. */
@RestController
@RequestMapping("/api/projects")
public class ProjectsController {
    @GetMapping public ResponseEntity<?> listProjects(@RequestParam(required = false) Long communityId, @RequestParam(required = false) String status) { throw unavailable(); }
    @GetMapping("/{id}") public ResponseEntity<?> getProject(@PathVariable Long id) { throw unavailable(); }
    @PostMapping public ResponseEntity<?> createProject(@RequestBody(required = false) Object request) { throw unavailable(); }
    @GetMapping("/metrics") public ResponseEntity<?> getMetrics(@RequestParam(required = false) Long communityId) { throw unavailable(); }
    @PostMapping("/{projectId}/advance") public ResponseEntity<?> advanceProject(@PathVariable Long projectId) { throw unavailable(); }
    @PostMapping("/from-resolution") public ResponseEntity<?> createFromResolution(@RequestBody(required = false) Object request) { throw unavailable(); }
    @PostMapping("/{projectId}/milestones") public ResponseEntity<?> addMilestone(@PathVariable Long projectId, @RequestBody(required = false) Object request) { throw unavailable(); }
    @PostMapping("/{projectId}/expenses") public ResponseEntity<?> addExpense(@PathVariable Long projectId, @RequestBody(required = false) Object request) { throw unavailable(); }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Project, milestone and expense storage are not configured");
    }
}
