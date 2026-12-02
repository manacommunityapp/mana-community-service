package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationEduSysService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * EDU-015: External EduSys Integration Proof of Concept endpoints.
 */
@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationEduSysController {
    private final EducationEduSysService service;

    @GetMapping("/institutions/{institutionId}/edusys/connector")
    public Map<String, Object> connector(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId) {
        return service.getConnector(actor, institutionId);
    }

    @PutMapping("/institutions/{institutionId}/edusys/connector")
    public Map<String, Object> saveConnector(@AuthenticationPrincipal UserPrincipal actor,
                                             @PathVariable long institutionId,
                                             @RequestBody Map<String, Object> body) {
        return service.saveConnector(actor, institutionId, body);
    }

    @PostMapping("/institutions/{institutionId}/edusys/test-connection")
    public Map<String, Object> testConnection(@AuthenticationPrincipal UserPrincipal actor,
                                              @PathVariable long institutionId) {
        return service.testConnection(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/edusys/sync")
    public Map<String, Object> runSync(@AuthenticationPrincipal UserPrincipal actor,
                                       @PathVariable long institutionId,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return service.runSync(actor, institutionId, body);
    }

    @GetMapping("/institutions/{institutionId}/edusys/runs")
    public List<Map<String, Object>> syncRuns(@AuthenticationPrincipal UserPrincipal actor,
                                              @PathVariable long institutionId) {
        return service.syncRuns(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/edusys/webhooks/simulate")
    public Map<String, Object> simulateWebhook(@AuthenticationPrincipal UserPrincipal actor,
                                               @PathVariable long institutionId,
                                               @RequestBody(required = false) Map<String, Object> body) {
        return service.simulateWebhook(actor, institutionId, body);
    }

    @PostMapping("/edusys/webhooks/{institutionId}")
    public Map<String, Object> inboundWebhook(@PathVariable long institutionId,
                                              @RequestHeader(value = "X-EduSys-Signature", required = false) String signature,
                                              @RequestBody String rawPayload) {
        return service.handleInboundWebhook(institutionId, signature, rawPayload);
    }
}
