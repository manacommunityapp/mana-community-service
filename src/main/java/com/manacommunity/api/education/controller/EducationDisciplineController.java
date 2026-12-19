package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationDisciplineService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/education/institutions/{institutionId}")
@RequiredArgsConstructor
public class EducationDisciplineController {
    private final EducationDisciplineService service;

    @PostMapping("/discipline/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                      @RequestBody Map<String, Object> body) {
        return service.createIncident(actor, institutionId, body);
    }

    @GetMapping("/discipline/incidents")
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                          @RequestParam(required = false) Long studentId,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(required = false) String severity) {
        return service.listIncidents(actor, institutionId, studentId, status, severity);
    }

    @PatchMapping("/discipline/incidents/{incidentId}")
    public Map<String, Object> update(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                      @PathVariable long incidentId, @RequestBody Map<String, Object> body) {
        return service.updateIncident(actor, institutionId, incidentId, body);
    }

    @PostMapping("/discipline/incidents/{incidentId}/followups")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> addFollowup(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                           @PathVariable long incidentId, @RequestBody Map<String, Object> body) {
        return service.addFollowup(actor, institutionId, incidentId, body);
    }

    @GetMapping("/discipline/incidents/{incidentId}/followups")
    public List<Map<String, Object>> followups(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                               @PathVariable long incidentId) {
        return service.followups(actor, institutionId, incidentId);
    }

    @PostMapping("/discipline/followups/{followupId}/complete")
    public Map<String, Object> complete(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                        @PathVariable long followupId) {
        return service.completeFollowup(actor, institutionId, followupId);
    }

    @GetMapping("/students/{studentId}/discipline/summary")
    public Map<String, Object> summary(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                       @PathVariable long studentId) {
        return service.studentSummary(actor, institutionId, studentId);
    }
}
