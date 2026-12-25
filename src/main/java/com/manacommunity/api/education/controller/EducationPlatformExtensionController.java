package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationPlatformExtensionService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * School ERP enterprise extensions: white-label branding & custom domain microsites,
 * parent/student/staff surveys, holistic progress cards, undo & recovery centre, and campus CCTV links.
 */
@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationPlatformExtensionController {
    private final EducationPlatformExtensionService service;

    // White-label branding & public domain microsite
    @GetMapping("/institutions/{institutionId}/branding")
    public Map<String, Object> branding(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId) {
        return service.getBranding(actor, institutionId);
    }

    @PutMapping("/institutions/{institutionId}/branding")
    public Map<String, Object> saveBranding(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.upsertBranding(actor, institutionId, body);
    }

    @GetMapping("/public/institutions/{code}/branding")
    public Map<String, Object> publicBranding(@PathVariable String code) {
        return service.publicBrandingByCode(code);
    }

    @GetMapping("/public/domains/{domain}/microsite")
    public Map<String, Object> publicDomainMicrosite(@PathVariable String domain) {
        return service.publicBrandingByDomain(domain);
    }

    // Surveys & Feedback
    @PostMapping("/institutions/{institutionId}/surveys")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createSurvey(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.createSurvey(actor, institutionId, body);
    }

    @GetMapping("/institutions/{institutionId}/surveys")
    public List<Map<String, Object>> surveys(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                             @RequestParam(required = false) String audience) {
        return service.listSurveys(actor, institutionId, audience);
    }

    @PatchMapping("/institutions/{institutionId}/surveys/{surveyId}/status")
    public Map<String, Object> surveyStatus(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                            @PathVariable long surveyId, @RequestBody Map<String, Object> body) {
        return service.updateSurveyStatus(actor, institutionId, surveyId, body);
    }

    @PostMapping("/institutions/{institutionId}/surveys/{surveyId}/responses")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> respondSurvey(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                             @PathVariable long surveyId, @RequestBody Map<String, Object> body) {
        return service.submitSurveyResponse(actor, institutionId, surveyId, body);
    }

    @GetMapping("/institutions/{institutionId}/surveys/{surveyId}/responses")
    public List<Map<String, Object>> surveyResponses(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                                     @PathVariable long surveyId) {
        return service.listSurveyResponses(actor, institutionId, surveyId);
    }

    // Holistic Progress Cards
    @PostMapping("/institutions/{institutionId}/holistic/rubrics")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createRubric(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.createHolisticRubric(actor, institutionId, body);
    }

    @GetMapping("/institutions/{institutionId}/holistic/rubrics")
    public List<Map<String, Object>> rubrics(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId) {
        return service.listHolisticRubrics(actor, institutionId);
    }

    @PostMapping("/institutions/{institutionId}/students/{studentId}/holistic-assessments")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> recordHolistic(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                              @PathVariable long studentId, @RequestBody Map<String, Object> body) {
        return service.recordHolisticAssessment(actor, institutionId, studentId, body);
    }

    @GetMapping("/institutions/{institutionId}/students/{studentId}/holistic-assessments")
    public List<Map<String, Object>> holisticAssessments(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                                         @PathVariable long studentId) {
        return service.studentHolisticAssessments(actor, institutionId, studentId);
    }

    // Undo & Recovery Centre
    @PostMapping("/institutions/{institutionId}/recovery-bin")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> archiveRecord(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.archiveToRecoveryBin(actor, institutionId, body);
    }

    @GetMapping("/institutions/{institutionId}/recovery-bin")
    public List<Map<String, Object>> recoveryBin(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                                 @RequestParam(required = false) String status) {
        return service.listRecoveryBin(actor, institutionId, status);
    }

    @PostMapping("/institutions/{institutionId}/recovery-bin/{itemId}/restore")
    public Map<String, Object> restoreRecord(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId, @PathVariable long itemId) {
        return service.restoreFromRecoveryBin(actor, institutionId, itemId);
    }

    // Campus CCTV Bridge
    @PostMapping("/institutions/{institutionId}/campus/cctv-links")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createCctvLink(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.createCctvLink(actor, institutionId, body);
    }

    @GetMapping("/institutions/{institutionId}/campus/cctv-links")
    public List<Map<String, Object>> cctvLinks(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId) {
        return service.listCctvLinks(actor, institutionId);
    }

    @DeleteMapping("/institutions/{institutionId}/campus/cctv-links/{linkId}")
    public Map<String, Object> deleteCctvLink(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId, @PathVariable long linkId) {
        return service.deleteCctvLink(actor, institutionId, linkId);
    }
}
