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

    @PostMapping("/appointments")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AppointmentDto> bookAppointment(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody BookAppointmentRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.bookAppointment(resolveTenantId(principal, tenantId, false), userId, req));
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

    // ── Auto-Refill Subscriptions ─────────────────────────────────────────────

    @GetMapping("/pharmacy/subscriptions/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<PharmacyRefillSubscriptionDto>> getMyRefillSubscriptions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyRefillSubscriptions(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/pharmacy/subscriptions")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PharmacyRefillSubscriptionDto> createRefillSubscription(
            @RequestBody CreateRefillSubscriptionRequest request,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.createRefillSubscription(resolveTenantId(principal, tenantId, false), userId, request));
    }

    @PatchMapping("/pharmacy/subscriptions/{id}/toggle")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PharmacyRefillSubscriptionDto> toggleRefillSubscription(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.toggleRefillSubscription(resolveTenantId(principal, tenantId, false), userId, id));
    }

    // ── Appointment Reminders ─────────────────────────────────────────────────

    @PostMapping("/appointments/{uuid}/reminder")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AppointmentReminderDto> setAppointmentReminder(
            @PathVariable UUID uuid,
            @RequestBody SetAppointmentReminderRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.setAppointmentReminder(userId, uuid, request));
    }

    @DeleteMapping("/appointments/{uuid}/reminder")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> clearAppointmentReminder(
            @PathVariable UUID uuid,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = requireUserId(principal);
        healthDomainService.clearAppointmentReminder(userId, uuid);
        return ResponseEntity.noContent().build();
    }

    // ── IPD Bed Availability ──────────────────────────────────────────────────

    @GetMapping("/ipd/bed-availability")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<BedAvailabilityDto> getBedAvailability(
            @RequestParam String hospital) {
        return ResponseEntity.ok(healthDomainService.getBedAvailability(hospital));
    }

    // ── Surgery Care ──────────────────────────────────────────────────────────

    @PostMapping("/surgery/request")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<SurgeryRequestDto> createSurgeryRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody CreateSurgeryRequestRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.createSurgeryRequest(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/surgery/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<SurgeryRequestDto>> getMySurgeryRequests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMySurgeryRequests(resolveTenantId(principal, tenantId, false), userId));
    }

    // ── Dental ────────────────────────────────────────────────────────────────

    @GetMapping("/dental/findings/{patientUuid}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<DentalFindingDto>> getDentalFindings(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID patientUuid,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        Long resolvedTenant = resolveTenantId(principal, tenantId, false);
        return ResponseEntity.ok(healthDomainService.getDentalFindings(resolvedTenant, userId, isAdmin(principal), patientUuid));
    }

    @PostMapping("/dental/packages/book")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<DentalPackageBookingDto> bookDentalPackage(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody Map<String, String> body) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.bookDentalPackage(resolveTenantId(principal, tenantId, false), userId, body));
    }

    // ── ABHA Health ID ────────────────────────────────────────────────────────

    @GetMapping("/abha/profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AbhaProfileDto> getAbhaProfile(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getAbhaProfile(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/abha/link")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AbhaProfileDto> linkAbhaId(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody Map<String, String> body) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.linkAbhaId(resolveTenantId(principal, tenantId, false), userId, body.get("abhaNumber")));
    }

    @GetMapping("/abha/consent-requests")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<AbhaConsentRequestDto>> getAbhaConsentRequests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getAbhaConsentRequests(resolveTenantId(principal, tenantId, false), userId));
    }

    @PatchMapping("/abha/consent-requests/{uuid}/approve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AbhaConsentRequestDto> approveAbhaConsent(
            @PathVariable UUID uuid,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.updateAbhaConsent(userId, uuid, true));
    }

    @PatchMapping("/abha/consent-requests/{uuid}/revoke")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AbhaConsentRequestDto> revokeAbhaConsent(
            @PathVariable UUID uuid,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.updateAbhaConsent(userId, uuid, false));
    }

    // ── Second Opinion ────────────────────────────────────────────────────────

    @PostMapping("/second-opinion/request")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<SecondOpinionRequestDto> requestSecondOpinion(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody CreateSecondOpinionRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.requestSecondOpinion(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/second-opinion/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<SecondOpinionRequestDto>> getMySecondOpinionRequests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMySecondOpinionRequests(resolveTenantId(principal, tenantId, false), userId));
    }

    // ── Digital Prescription ──────────────────────────────────────────────────

    @PostMapping("/prescriptions/generate")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<DigitalPrescriptionDto> generateDigitalPrescription(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody GeneratePrescriptionRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.generateDigitalPrescription(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/prescriptions/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<DigitalPrescriptionDto>> getMyPrescriptions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyPrescriptions(resolveTenantId(principal, tenantId, false), userId));
    }

    // ── Oncology Care Journey ─────────────────────────────────────────────────

    @GetMapping("/oncology/journey/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<OncologyJourneyDto>> getMyOncologyJourneys(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyOncologyJourneys(resolveTenantId(principal, tenantId, false), userId));
    }

    // ── Mental Health ─────────────────────────────────────────────────────────

    @PostMapping("/mental-health/sessions/book")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MentalHealthSessionDto> bookMentalHealthSession(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody BookMentalHealthSessionRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.bookMentalHealthSession(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/mental-health/sessions/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<MentalHealthSessionDto>> getMyMentalHealthSessions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyMentalHealthSessions(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/mental-health/mood")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MoodCheckInDto> logMood(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody LogMoodRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.logMood(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/mental-health/mood/history")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<MoodCheckInDto>> getMoodHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMoodHistory(resolveTenantId(principal, tenantId, false), userId));
    }

    // ── Insurance Claims ──────────────────────────────────────────────────────

    @PostMapping("/insurance/claims/intimate")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<InsuranceClaimDto> intimateClaim(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody IntimateInsuranceClaimRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.intimateClaim(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/insurance/claims/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<InsuranceClaimDto>> getMyClaims(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyClaims(resolveTenantId(principal, tenantId, false), userId));
    }

    @GetMapping("/insurance/claims/{uuid}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<InsuranceClaimDto> getClaimByUuid(
            @PathVariable UUID uuid,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getClaimByUuid(userId, uuid));
    }

    // ── OPD Queue ─────────────────────────────────────────────────────────────

    @PostMapping("/queue/join")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OpdQueueEntryDto> joinOpdQueue(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody JoinOpdQueueRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.joinOpdQueue(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/queue/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OpdQueueEntryDto> getMyQueueEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyQueueEntry(resolveTenantId(principal, tenantId, false), userId));
    }

    @DeleteMapping("/queue/leave")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> leaveOpdQueue(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        healthDomainService.leaveOpdQueue(resolveTenantId(principal, tenantId, false), userId);
        return ResponseEntity.noContent().build();
    }

    // ── Hospital Network ──────────────────────────────────────────────────────

    @GetMapping("/hospitals/network")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<NetworkHospitalDto>> getNetworkHospitals(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String specialty) {
        return ResponseEntity.ok(healthDomainService.getNetworkHospitals(resolveTenantId(principal, tenantId, false), city, specialty));
    }

    // ── Mana Gold ─────────────────────────────────────────────────────────────

    @PostMapping("/gold/subscribe")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<GoldMembershipDto> subscribeGold(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestBody SubscribeGoldRequest req) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.subscribeGold(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/gold/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<GoldMembershipDto> getMyGoldMembership(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getMyGoldMembership(resolveTenantId(principal, tenantId, false), userId));
    }

    @DeleteMapping("/gold/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> cancelGoldMembership(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        healthDomainService.cancelGoldMembership(resolveTenantId(principal, tenantId, false), userId);
        return ResponseEntity.noContent().build();
    }

    // ── Round 6: Condition Groups, Language Preference, Insurance Coverage ────

    @GetMapping("/specialties/condition-groups")
    public ResponseEntity<List<ConditionGroupDto>> getConditionGroups(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        return ResponseEntity.ok(healthDomainService.getConditionGroups(resolveTenantId(principal, tenantId, true)));
    }

    @PostMapping("/appointments/language-preference")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> setLanguagePreference(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody LanguagePreferenceRequest req,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        healthDomainService.setLanguagePreference(resolveTenantId(principal, tenantId, false), userId, req);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/surgery/insurance-coverage/{procedureId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<InsuranceCoverageDto> getSurgeryInsuranceCoverage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String procedureId,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getSurgeryInsuranceCoverage(resolveTenantId(principal, tenantId, false), userId, procedureId));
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

    // ── Round 7 Endpoints ─────────────────────────────────────────────────────

    @GetMapping("/labs/categories")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<LabCategoryDto>> getLabCategories(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getLabCategories(resolveTenantId(principal, tenantId, false), userId));
    }

    @GetMapping("/labs/individual-tests")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<IndividualLabTestDto>> getIndividualLabTests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String category) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getIndividualLabTests(resolveTenantId(principal, tenantId, false), userId, category));
    }

    @GetMapping("/surgery/condition-shortcuts")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<SurgeryConditionShortcutDto>> getSurgeryConditionShortcuts(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getSurgeryConditionShortcuts(resolveTenantId(principal, tenantId, false), userId));
    }

    @PostMapping("/cancer/expert-opinion")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ExpertOpinionStatusDto> submitExpertOpinionRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody ExpertOpinionRequestDto req,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.submitExpertOpinionRequest(resolveTenantId(principal, tenantId, false), userId, req));
    }

    @GetMapping("/doctors/walk-in")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<DoctorDto>> getWalkInDoctors(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String specialty) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getWalkInDoctors(resolveTenantId(principal, tenantId, false), userId, specialty));
    }

    // ── Round 8 Endpoints ─────────────────────────────────────────────────────

    @GetMapping("/doctors")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<DoctorDto>> getDoctors(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long userId = requireUserId(principal);
        return ResponseEntity.ok(healthDomainService.getDoctors(resolveTenantId(principal, tenantId, false), userId));
    }

    @GetMapping("/radiology/centers")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<RadiologyCenterDto>> getRadiologyCenters(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String modality) {
        return ResponseEntity.ok(healthDomainService.getRadiologyCenters(resolveTenantId(principal, tenantId, false), modality));
    }

    @GetMapping("/blood-bank/availability")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<BloodBankAvailabilityDto>> getBloodBankAvailability(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        return ResponseEntity.ok(healthDomainService.getBloodBankAvailability(resolveTenantId(principal, tenantId, false)));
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
