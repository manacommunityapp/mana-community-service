package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationAdmissionsPipelineService;
import com.manacommunity.api.education.service.EducationHealthService;
import com.manacommunity.api.education.service.EducationProcurementService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Health room, admissions pipeline extras, procurement and the asset register. */
@RestController
@RequestMapping("/api/education/institutions/{institutionId}")
@RequiredArgsConstructor
public class EducationOperationsGapsController {
    private final EducationHealthService health;
    private final EducationAdmissionsPipelineService admissions;
    private final EducationProcurementService procurement;

    // ---- Health ----
    @PostMapping("/health/nurse-visits")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> recordVisit(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return health.recordVisit(a, institutionId, body);
    }

    @GetMapping("/health/nurse-visits")
    public List<Map<String, Object>> visits(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                            @RequestParam(required = false) Long studentId, @RequestParam(required = false) Boolean injuriesOnly) {
        return health.visits(a, institutionId, studentId, injuriesOnly);
    }

    @PostMapping("/health/checkups")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> recordCheckup(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return health.recordCheckup(a, institutionId, body);
    }

    @GetMapping("/health/checkups")
    public List<Map<String, Object>> checkups(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(required = false) Long studentId) {
        return health.checkups(a, institutionId, studentId);
    }

    @GetMapping("/health/checkups/due")
    public List<Map<String, Object>> checkupsDue(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(defaultValue = "30") int withinDays) {
        return health.checkupsDue(a, institutionId, withinDays);
    }

    // ---- Admissions ----
    @GetMapping("/admissions/pipeline")
    public List<Map<String, Object>> pipeline(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(defaultValue = "false") boolean onlyFlagged) {
        return admissions.pipeline(a, institutionId, onlyFlagged);
    }

    @PostMapping("/enquiries/{enquiryId}/tests")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> scheduleTest(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long enquiryId, @RequestBody Map<String, Object> body) {
        return admissions.scheduleTest(a, institutionId, enquiryId, body);
    }

    @GetMapping("/admission-tests")
    public List<Map<String, Object>> tests(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                           @RequestParam(required = false) Long enquiryId, @RequestParam(required = false) String status) {
        return admissions.tests(a, institutionId, enquiryId, status);
    }

    @PostMapping("/admission-tests/{testId}/outcome")
    public Map<String, Object> testOutcome(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long testId, @RequestBody Map<String, Object> body) {
        return admissions.recordTestOutcome(a, institutionId, testId, body);
    }

    @PutMapping("/enquiries/{enquiryId}/documents")
    public Map<String, Object> setDocument(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long enquiryId, @RequestBody Map<String, Object> body) {
        return admissions.setDocument(a, institutionId, enquiryId, body);
    }

    @GetMapping("/enquiries/{enquiryId}/documents")
    public List<Map<String, Object>> documents(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long enquiryId) {
        return admissions.documents(a, institutionId, enquiryId);
    }

    @PostMapping("/enquiries/{enquiryId}/followups")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> addFollowup(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long enquiryId, @RequestBody Map<String, Object> body) {
        return admissions.addFollowup(a, institutionId, enquiryId, body);
    }

    @GetMapping("/enquiries/{enquiryId}/followups")
    public List<Map<String, Object>> followups(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long enquiryId) {
        return admissions.followups(a, institutionId, enquiryId);
    }

    @PostMapping("/admission-followups/{followupId}/complete")
    public Map<String, Object> completeFollowup(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long followupId) {
        return admissions.completeFollowup(a, institutionId, followupId);
    }

    // ---- Vendors & purchase requests ----
    @PostMapping("/vendors")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createVendor(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return procurement.createVendor(a, institutionId, body);
    }

    @GetMapping("/vendors")
    public List<Map<String, Object>> vendors(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(defaultValue = "false") boolean activeOnly) {
        return procurement.vendors(a, institutionId, activeOnly);
    }

    @PatchMapping("/vendors/{vendorId}/active")
    public Map<String, Object> vendorActive(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long vendorId, @RequestBody Map<String, Object> body) {
        return procurement.setVendorActive(a, institutionId, vendorId, Boolean.TRUE.equals(body.get("active")));
    }

    @PostMapping("/purchase-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createRequest(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return procurement.createRequest(a, institutionId, body);
    }

    @GetMapping("/purchase-requests")
    public List<Map<String, Object>> requests(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(required = false) String status) {
        return procurement.requests(a, institutionId, status);
    }

    @GetMapping("/purchase-requests/{requestId}")
    public Map<String, Object> request(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long requestId) {
        return procurement.request(a, institutionId, requestId);
    }

    @PostMapping("/purchase-requests/{requestId}/submit")
    public Map<String, Object> submit(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long requestId) {
        return procurement.submit(a, institutionId, requestId);
    }

    @PostMapping("/purchase-requests/{requestId}/decision")
    public Map<String, Object> decide(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long requestId, @RequestBody Map<String, Object> body) {
        return procurement.decide(a, institutionId, requestId, body);
    }

    @PostMapping("/purchase-requests/{requestId}/order")
    public Map<String, Object> order(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long requestId, @RequestBody(required = false) Map<String, Object> body) {
        return procurement.markOrdered(a, institutionId, requestId, body == null ? Map.of() : body);
    }

    @PostMapping("/purchase-requests/{requestId}/receive")
    public Map<String, Object> receive(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long requestId, @RequestBody Map<String, Object> body) {
        return procurement.receive(a, institutionId, requestId, body);
    }

    @PostMapping("/purchase-requests/{requestId}/cancel")
    public Map<String, Object> cancel(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long requestId) {
        return procurement.cancel(a, institutionId, requestId);
    }

    // ---- Assets ----
    @PostMapping("/assets")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createAsset(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return procurement.createAsset(a, institutionId, body);
    }

    @GetMapping("/assets")
    public List<Map<String, Object>> assets(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(required = false) String status) {
        return procurement.assets(a, institutionId, status);
    }

    @PatchMapping("/assets/{assetId}")
    public Map<String, Object> updateAsset(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long assetId, @RequestBody Map<String, Object> body) {
        return procurement.updateAsset(a, institutionId, assetId, body);
    }

    @PostMapping("/assets/{assetId}/maintenance")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> scheduleMaintenance(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long assetId, @RequestBody Map<String, Object> body) {
        return procurement.scheduleMaintenance(a, institutionId, assetId, body);
    }

    @PostMapping("/asset-maintenance/{maintenanceId}/complete")
    public Map<String, Object> completeMaintenance(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long maintenanceId, @RequestBody Map<String, Object> body) {
        return procurement.completeMaintenance(a, institutionId, maintenanceId, body);
    }

    @GetMapping("/asset-maintenance")
    public List<Map<String, Object>> assetMaintenance(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                                      @RequestParam(required = false) Long assetId, @RequestParam(defaultValue = "false") boolean dueOnly) {
        return procurement.maintenance(a, institutionId, assetId, dueOnly);
    }
}
