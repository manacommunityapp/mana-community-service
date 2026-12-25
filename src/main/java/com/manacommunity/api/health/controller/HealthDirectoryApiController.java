package com.manacommunity.api.health.controller;

import com.manacommunity.api.health.dto.HealthDtos.*;
import com.manacommunity.api.health.entity.HealthCampRegistration;
import com.manacommunity.api.health.enums.HealthEnums.CareJourneyStage;
import com.manacommunity.api.health.enums.HealthEnums.ProviderCategory;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/health")
public class HealthDirectoryApiController {

    private final HealthDomainService healthDomainService;

    public HealthDirectoryApiController(HealthDomainService healthDomainService) {
        this.healthDomainService = healthDomainService;
    }

    @GetMapping("/providers")
    public ResponseEntity<List<ProviderSummaryDto>> getProviders(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) ProviderCategory category) {
        return ResponseEntity.ok(healthDomainService.getProviders(resolveTenantId(principal, tenantId, true), category));
    }

    @GetMapping("/camps/upcoming")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CampDto>> getUpcomingCamps(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        return ResponseEntity.ok(healthDomainService.getUpcomingCamps(resolveTenantId(principal, tenantId, false)));
    }

    @PostMapping("/camps/{campId}/register")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HealthCampRegistration> registerForCamp(
            @PathVariable Long campId,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) Map<String, String> body) {
        Long userId = requireUserId(principal);
        UUID patientId = (body != null && body.containsKey("patientId")) ? UUID.fromString(body.get("patientId")) : null;
        return ResponseEntity.ok(healthDomainService.registerForCamp(campId, userId, patientId));
    }

    @GetMapping("/appointments/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<AppointmentDto>> getMyAppointments(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyAppointments(resolveTenantId(principal, tenantId, false), userId));
    }

    @PutMapping("/appointments/{uuid}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, String>> cancelAppointment(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID uuid,
            @RequestParam(required = false) Long tenantId,
            @RequestBody(required = false) Map<String, String> body) {
        Long userId = requireUserId(principal);
        Long resolvedTenant = resolveTenantId(principal, tenantId, false);
        String reason = (body != null && body.containsKey("reason")) ? body.get("reason") : "Cancelled by resident";
        healthDomainService.cancelAppointment(resolvedTenant, userId, isAdmin(principal), uuid, reason);
        return ResponseEntity.ok(Map.of("status", "SUCCESS", "message", "Appointment cancelled successfully"));
    }

    @GetMapping("/patients/family")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<PatientDto>> getFamilyMembers(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getFamilyMembers(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/patients/family")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PatientDto> addFamilyMember(
            @AuthenticationPrincipal UserPrincipal principal,
            @jakarta.validation.Valid @RequestBody AddPatientRequest request) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.addFamilyMember(resolveTenantId(principal, null, false), userId, request));
    }

    @GetMapping("/records/{patientUuid}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<MedicalRecordDto>> getPatientRecords(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID patientUuid,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        Long resolvedTenant = resolveTenantId(principal, tenantId, false);
        return ResponseEntity.ok(healthDomainService.getPatientRecords(resolvedTenant, userId, isAdmin(principal), patientUuid));
    }

    @PostMapping("/records")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MedicalRecordDto> addPatientRecord(
            @AuthenticationPrincipal UserPrincipal principal,
            @jakarta.validation.Valid @RequestBody CreateMedicalRecordRequest request,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        Long resolvedTenant = resolveTenantId(principal, tenantId, false);
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                .body(healthDomainService.addPatientRecord(resolvedTenant, userId, isAdmin(principal), request));
    }

    @GetMapping("/benefits/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<BenefitsSummaryDto> getBenefitsSummary(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getBenefitsSummary(resolveTenantId(principal, tenantId, false), userId));
    }

    @GetMapping("/care-journeys/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CareJourneyDto>> getMyCareJourneys(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyCareJourneys(resolveTenantId(principal, tenantId, false), userId));
    }

    @PutMapping("/care-journeys/{uuid}/stage")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CareJourneyDto> advanceCareJourneyStage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID uuid,
            @RequestParam(required = false) Long tenantId,
            @RequestBody Map<String, String> body) {
        Long userId = requireUserId(principal);
        Long resolvedTenant = resolveTenantId(principal, tenantId, false);
        CareJourneyStage stage = CareJourneyStage.valueOf(body.getOrDefault("stage", "APPOINTMENT_BOOKED"));
        return ResponseEntity.ok(healthDomainService.advanceCareJourneyStage(resolvedTenant, userId, isAdmin(principal), uuid, stage));
    }

    @PostMapping("/labs/home-collection/book")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<LabHomeCollectionDto> bookLabHomeCollection(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody LabHomeCollectionBookingRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.bookLabHomeCollection(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/labs/home-collection/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<LabHomeCollectionDto>> getMyLabCollections(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyLabCollections(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/pharmacy/orders")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MedicineOrderDto> placeMedicineOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody PlaceMedicineOrderRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.placeMedicineOrder(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/pharmacy/orders/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<MedicineOrderDto>> getMyMedicineOrders(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyMedicineOrders(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/ambulance/book")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AmbulanceBookingDto> bookAmbulance(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody AmbulanceBookingRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.bookAmbulance(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/ambulance/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<AmbulanceBookingDto>> getMyAmbulanceBookings(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyAmbulanceBookings(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/emergency/callback")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EmergencyCallbackDto> requestEmergencyCallback(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody EmergencyCallbackRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.requestEmergencyCallback(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/emergency/callbacks/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<EmergencyCallbackDto>> getMyCallbacks(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyCallbacks(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/ipd/book")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<IpdAdmissionDto> bookIpdAdmission(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody IpdAdmissionRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.bookIpdAdmission(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/ipd/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<IpdAdmissionDto>> getMyIpdAdmissions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyIpdAdmissions(resolveTenantId(principal, tenantId, false), userId));
    }

    @GetMapping("/departments")
    public ResponseEntity<List<String>> getDepartments() {
        return ResponseEntity.ok(List.of(
                "General Medicine", "Cardiology", "Orthopedics", "Pediatrics",
                "Gynecology", "Dermatology", "ENT", "Ophthalmology",
                "Neurology", "Psychiatry", "Dental", "Physiotherapy"
        ));
    }

    @GetMapping("/specialties/condition-groups")
    public ResponseEntity<List<ConditionGroupDto>> getConditionGroups(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        return ResponseEntity.ok(healthDomainService.getConditionGroups(resolveTenantId(principal, tenantId, true)));
    }

    @PostMapping("/triage")
    public ResponseEntity<Map<String, Object>> triageSymptom(@RequestBody Map<String, String> body) {
        String query = body.getOrDefault("query", "").toLowerCase();
        boolean isEmergency = query.contains("chest pain") || query.contains("shortness of breath") || query.contains("heart") || query.contains("fainted");

        return ResponseEntity.ok(Map.of(
                "query", query,
                "isEmergency", isEmergency,
                "urgency", isEmergency ? "EMERGENCY_RED" : "ROUTINE",
                "recommendedSpecialty", isEmergency ? "Emergency Cardiology / Casualty" : "General Physician",
                "actionAdvice", isEmergency
                        ? "Immediate attention recommended. Please contact community ambulance or dial emergency 112 / Apollo Hospital."
                        : "Book a consultation with a registered community general practitioner.",
                "disclaimer", "This triage is for informational guidance only and is not an automated medical diagnosis."
        ));
    }

    @GetMapping("/labs/categories")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<LabCategoryDto>> getLabCategories(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getLabCategories(resolveTenantId(principal, tenantId, false), userId));
    }

    @GetMapping("/surgery/condition-shortcuts")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<SurgeryConditionShortcutDto>> getSurgeryConditionShortcuts(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getSurgeryConditionShortcuts(resolveTenantId(principal, tenantId, false), userId));
    }

    // ── Not built yet ─────────────────────────────────────────────────────────
    // Nothing is stored for these, so they say so. Never return sample records here:
    // a resident can't tell an invented claim, booking or blood stock from a real one.

    @RequestMapping({"/pharmacy/subscriptions",
            "/pharmacy/subscriptions/my",
            "/pharmacy/subscriptions/{id}/toggle"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> refillSubscriptions() { throw notAvailable("Medicine refill subscriptions"); }

    @RequestMapping("/appointments/{uuid}/reminder")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> appointmentReminders() { throw notAvailable("Appointment reminders"); }

    @RequestMapping("/appointments/language-preference")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> languagePreference() { throw notAvailable("Language preferences for appointments"); }

    @RequestMapping("/ipd/bed-availability")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> bedAvailability() { throw notAvailable("Live hospital bed availability"); }

    @RequestMapping({"/surgery/request",
            "/surgery/my",
            "/surgery/insurance-coverage/{procedureId}"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> surgeryRequests() { throw notAvailable("Surgery requests and cover checks"); }

    @RequestMapping({"/dental/findings/{patientUuid}",
            "/dental/packages/book"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> dental() { throw notAvailable("Dental findings and packages"); }

    @RequestMapping({"/abha/profile",
            "/abha/link",
            "/abha/consent-requests",
            "/abha/consent-requests/{uuid}/approve",
            "/abha/consent-requests/{uuid}/revoke"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> abha() { throw notAvailable("ABHA health ID"); }

    @RequestMapping({"/second-opinion/request",
            "/second-opinion/my",
            "/cancer/expert-opinion"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> secondOpinions() { throw notAvailable("Second opinions"); }

    @RequestMapping({"/prescriptions/generate",
            "/prescriptions/my"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> digitalPrescriptions() { throw notAvailable("Digital prescriptions"); }

    @RequestMapping("/oncology/journey/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> oncologyJourney() { throw notAvailable("Cancer care journeys"); }

    @RequestMapping({"/mental-health/sessions/book",
            "/mental-health/sessions/my",
            "/mental-health/mood",
            "/mental-health/mood/history"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> mentalHealth() { throw notAvailable("Therapy sessions and mood history"); }

    @RequestMapping({"/insurance/claims/intimate",
            "/insurance/claims/my",
            "/insurance/claims/{uuid}"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> insuranceClaims() { throw notAvailable("Health insurance claims"); }

    @RequestMapping({"/queue/join",
            "/queue/my",
            "/queue/leave"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> opdQueue() { throw notAvailable("Clinic queues"); }

    @RequestMapping("/hospitals/network")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> hospitalNetwork() { throw notAvailable("The hospital network list"); }

    @RequestMapping({"/gold/subscribe",
            "/gold/my",
            "/gold/cancel"})
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> goldMembership() { throw notAvailable("Mana Gold membership"); }

    @RequestMapping("/labs/individual-tests")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> individualLabTests() { throw notAvailable("Individual lab tests"); }

    @RequestMapping("/radiology/centers")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> radiologyCenters() { throw notAvailable("The radiology centre list"); }

    @RequestMapping("/blood-bank/availability")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> bloodBank() { throw notAvailable("Blood bank stock"); }

    private static ResponseStatusException notAvailable(String feature) {
        return new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, "Not available yet: " + feature);
    }

    private Long requireUserId(UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.getId();
    }

    private Long resolveTenantId(UserPrincipal principal, Long requestedTenantId, boolean allowAnonymousPublic) {
        Long activeTenant = TenantContextHolder.get();
        if (principal == null) {
            if (!allowAnonymousPublic) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            return requestedTenantId != null ? requestedTenantId : (activeTenant != null ? activeTenant : 1L);
        }
        boolean isSuperAdmin = principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        Long callerTenant = activeTenant != null ? activeTenant : principal.getCommunityId();
        if (isSuperAdmin) {
            return requestedTenantId != null ? requestedTenantId : callerTenant;
        }
        if (requestedTenantId != null && callerTenant != null && !callerTenant.equals(requestedTenantId)) {
            throw new AccessDeniedException("Cross-tenant health access denied for tenant " + requestedTenantId);
        }
        if (callerTenant == null) {
            throw new AccessDeniedException("Active community context is required");
        }
        return callerTenant;
    }

    private boolean isAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority())
                        || "ROLE_ADMIN".equals(a.getAuthority())
                        || "ROLE_COMMUNITY_ADMIN".equals(a.getAuthority()));
    }
}
