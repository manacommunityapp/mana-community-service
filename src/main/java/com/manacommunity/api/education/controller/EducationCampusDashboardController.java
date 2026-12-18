package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationCampusDashboardService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Management dashboard across campuses, optionally narrowed to one campus. */
@RestController
@RequestMapping("/api/education/institutions/{institutionId}")
@RequiredArgsConstructor
public class EducationCampusDashboardController {
    private final EducationCampusDashboardService service;

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(required = false) Long branchId) {
        return service.dashboard(a, institutionId, branchId);
    }
}
