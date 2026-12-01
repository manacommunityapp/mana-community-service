package com.manacommunity.api.cpn.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * Community Professional Network — member directory, job board, mentorship bookings,
 * and AI career coach stub.
 */
@RestController
@Profile("!prod")
@RequestMapping("/api/cpn")
@RequiredArgsConstructor
public class CpnController {

    @GetMapping("/directory")
    public ResponseEntity<List<Map<String, Object>>> getDirectory(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String domain) {
        throw unavailable();
    }

    @GetMapping("/jobs")
    public ResponseEntity<List<Map<String, Object>>> getJobs(
            @RequestParam(required = false) Long communityId) {
        throw unavailable();
    }

    @PostMapping("/jobs/{jobId}/referral")
    public ResponseEntity<Map<String, Object>> referJob(@PathVariable Long jobId) {
        throw unavailable();
    }

    @GetMapping("/mentors")
    public ResponseEntity<List<Map<String, Object>>> getMentors(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String domain) {
        throw unavailable();
    }

    @PostMapping("/mentors/{mentorId}/book")
    public ResponseEntity<Map<String, Object>> bookMentor(
            @PathVariable Long mentorId,
            @RequestBody Map<String, Object> body) {
        throw unavailable();
    }

    @GetMapping("/ai-coach")
    public ResponseEntity<Map<String, Object>> aiCoach(@RequestParam Long userId) {
        throw unavailable();
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Professional network persistence and referral services are not configured");
    }
}
