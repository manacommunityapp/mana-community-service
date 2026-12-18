package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationHrBridgeService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Bridge between education institutions and the platform HRM module (recruitment, appraisal, offboarding). */
@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationHrBridgeController {
    private final EducationHrBridgeService service;

    private static final String BASE = "/institutions/{institutionId}/hr";

    @GetMapping(BASE)
    public Map<String, Object> status(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.status(a, institutionId);
    }

    @PutMapping(BASE + "/link")
    public Map<String, Object> link(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.link(a, institutionId, body);
    }

    @DeleteMapping(BASE + "/link")
    public Map<String, Object> unlink(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.unlink(a, institutionId);
    }

    @PostMapping(BASE + "/provision")
    public Map<String, Object> provision(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.provision(a, institutionId, body);
    }

    @PostMapping(BASE + "/offboard")
    public Map<String, Object> offboard(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.offboard(a, institutionId, body);
    }

    @GetMapping(BASE + "/directory")
    public List<Map<String, Object>> directory(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.directory(a, institutionId);
    }

    @GetMapping(BASE + "/vacancies")
    public List<Map<String, Object>> vacancies(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.vacancies(a, institutionId);
    }

    @GetMapping(BASE + "/appraisals")
    public List<Map<String, Object>> appraisals(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.appraisals(a, institutionId);
    }

    @GetMapping(BASE + "/offboarding")
    public List<Map<String, Object>> offboarding(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.pendingOffboarding(a, institutionId);
    }

    /** Public careers list for the institution microsite. */
    @GetMapping("/public/institutions/{code}/vacancies")
    public List<Map<String, Object>> publicVacancies(@PathVariable String code) {
        return service.publicVacancies(code);
    }
}
