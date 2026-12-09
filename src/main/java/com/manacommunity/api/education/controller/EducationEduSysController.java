package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationEduSysService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * EDU-015: External EduSys Integration endpoints (disabled/hidden until enabled explicitly).
 */
@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.education.edusys.enabled", havingValue = "true", matchIfMissing = false)
public class EducationEduSysController {
    private final EducationEduSysService service;

    @GetMapping("/institutions/{institutionId}/edusys/connector")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> connector(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId) {
        return service.getConnector(actor, institutionId);
    }

    @PutMapping("/institutions/{institutionId}/edusys/connector")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> saveConnector(@AuthenticationPrincipal UserPrincipal actor,
                                             @PathVariable long institutionId,
                                             @RequestBody Map<String, Object> body) {
        return service.saveConnector(actor, institutionId, body);
    }

    @PostMapping("/institutions/{institutionId}/edusys/test-connection")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> testConnection(@AuthenticationPrincipal UserPrincipal actor,
                                              @PathVariable long institutionId) {
        return service.testConnection(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/edusys/sync")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> runSync(@AuthenticationPrincipal UserPrincipal actor,
                                       @PathVariable long institutionId,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return service.runSync(actor, institutionId, body);
    }

    @GetMapping("/institutions/{institutionId}/edusys/dead-letters")
    @PreAuthorize("isAuthenticated()")
    public List<Map<String, Object>> deadLetters(@AuthenticationPrincipal UserPrincipal actor,
                                                 @PathVariable long institutionId) {
        return service.deadLetters(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/edusys/dead-letters/{deadLetterId}/resolve")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> resolveDeadLetter(@AuthenticationPrincipal UserPrincipal actor,
                                                 @PathVariable long institutionId,
                                                 @PathVariable long deadLetterId,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return service.resolveDeadLetter(actor, institutionId, deadLetterId, body);
    }

    @GetMapping("/institutions/{institutionId}/edusys/runs")
    @PreAuthorize("isAuthenticated()")
    public List<Map<String, Object>> syncRuns(@AuthenticationPrincipal UserPrincipal actor,
                                              @PathVariable long institutionId) {
        return service.syncRuns(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/edusys/runs/{runId}/retry")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> retrySyncRun(@AuthenticationPrincipal UserPrincipal actor,
                                            @PathVariable long institutionId,
                                            @PathVariable long runId,
                                            @RequestBody(required = false) Map<String, Object> body) {
        return service.retrySyncRun(actor, institutionId, runId, body);
    }

    @PostMapping("/institutions/{institutionId}/edusys/pause")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> pauseConnector(@AuthenticationPrincipal UserPrincipal actor,
                                              @PathVariable long institutionId) {
        return service.pauseConnector(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/edusys/resume")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> resumeConnector(@AuthenticationPrincipal UserPrincipal actor,
                                               @PathVariable long institutionId) {
        return service.resumeConnector(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/edusys/webhooks/simulate")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> simulateWebhook(@AuthenticationPrincipal UserPrincipal actor,
                                               @PathVariable long institutionId,
                                               @RequestBody(required = false) Map<String, Object> body) {
        return service.simulateWebhook(actor, institutionId, body);
    }

    @PostMapping("/edusys/webhooks/{institutionId}")
    public Map<String, Object> inboundWebhook(@PathVariable long institutionId,
                                              @RequestHeader(value = "X-EduSys-Signature", required = false) String signature,
                                              @RequestHeader(value = "X-EduSys-Timestamp", required = false) String timestampHeader,
                                              @RequestHeader(value = "X-EduSys-Event-Id", required = false) String eventIdHeader,
                                              @RequestBody String rawPayload) {
        return service.handleInboundWebhook(institutionId, signature, timestampHeader, eventIdHeader, rawPayload);
    }
}
