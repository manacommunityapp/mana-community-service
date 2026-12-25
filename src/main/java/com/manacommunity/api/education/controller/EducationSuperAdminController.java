package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationSuperAdminService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Platform-level Education Super Admin governance endpoints.
 */
@RestController
@RequestMapping("/api/education/super-admin")
@RequiredArgsConstructor
public class EducationSuperAdminController {
    private final EducationSuperAdminService service;

    @GetMapping("/overview")
    public Map<String, Object> overview(@AuthenticationPrincipal UserPrincipal actor) {
        return service.overview(actor);
    }

    @GetMapping("/institutions")
    public List<Map<String, Object>> directory(@AuthenticationPrincipal UserPrincipal actor,
                                               @RequestParam(required = false) String status,
                                               @RequestParam(required = false) String q) {
        return service.directory(actor, status, q);
    }

    @GetMapping("/verifications")
    public List<Map<String, Object>> verifications(@AuthenticationPrincipal UserPrincipal actor,
                                                   @RequestParam(required = false) String status) {
        return service.verifications(actor, status);
    }

    @PostMapping("/verifications/{verificationId}/review")
    public Map<String, Object> reviewVerification(@AuthenticationPrincipal UserPrincipal actor,
                                                  @PathVariable long verificationId,
                                                  @RequestBody Map<String, Object> body) {
        return service.reviewVerification(actor, verificationId, body);
    }

    @GetMapping("/groups")
    public List<Map<String, Object>> groups(@AuthenticationPrincipal UserPrincipal actor) {
        return service.listGroups(actor);
    }

    @PostMapping("/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createGroup(@AuthenticationPrincipal UserPrincipal actor, @RequestBody Map<String, Object> body) {
        return service.createGroup(actor, body);
    }

    @PostMapping("/groups/{groupId}/institutions/{institutionId}")
    public Map<String, Object> attachInstitution(@AuthenticationPrincipal UserPrincipal actor,
                                                 @PathVariable long groupId,
                                                 @PathVariable long institutionId) {
        return service.attachInstitutionToGroup(actor, groupId, institutionId);
    }

    @GetMapping("/groups/{groupId}/analytics")
    public Map<String, Object> groupAnalytics(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long groupId) {
        return service.groupAnalytics(actor, groupId);
    }

    @GetMapping("/modules")
    public List<Map<String, Object>> moduleCatalog(@AuthenticationPrincipal UserPrincipal actor) {
        return service.moduleCatalog(actor);
    }

    @PutMapping("/modules/{moduleCode}")
    public Map<String, Object> togglePlatformModule(@AuthenticationPrincipal UserPrincipal actor,
                                                    @PathVariable String moduleCode,
                                                    @RequestBody Map<String, Object> body) {
        return service.togglePlatformModule(actor, moduleCode, body);
    }

    @GetMapping("/subscriptions")
    public List<Map<String, Object>> subscriptions(@AuthenticationPrincipal UserPrincipal actor) {
        return service.subscriptions(actor);
    }

    @PutMapping("/institutions/{institutionId}/subscription")
    public Map<String, Object> updateSubscription(@AuthenticationPrincipal UserPrincipal actor,
                                                  @PathVariable long institutionId,
                                                  @RequestBody Map<String, Object> body) {
        return service.updateInstitutionSubscription(actor, institutionId, body);
    }
}
