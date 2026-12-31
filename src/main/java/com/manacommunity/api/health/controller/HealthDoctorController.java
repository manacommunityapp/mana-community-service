package com.manacommunity.api.health.controller;

import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.AddDoctorRequest;
import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.DoctorAdminView;
import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.DoctorHoursRequest;
import com.manacommunity.api.health.dto.HealthDtos.AppointmentDto;
import com.manacommunity.api.health.dto.HealthDtos.BookAppointmentRequest;
import com.manacommunity.api.health.dto.HealthDtos.DoctorDto;
import com.manacommunity.api.health.enums.HealthEnums.AppointmentStatus;
import com.manacommunity.api.health.service.HealthDoctorService;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Real doctors, their free slots, and the appointments they confirm and complete. */
@RestController
@RequestMapping("/api/health")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HealthDoctorController {

    private static final String SOCIETY_ADMIN = "hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')";

    private final HealthDoctorService doctorService;
    private final LoggedInUserService loggedInUserService;

    public record StatusRequest(@NotNull(message = "Choose a status.") AppointmentStatus status, String reason) {}

    @GetMapping("/doctors")
    public List<DoctorDto> getDoctors() {
        return doctorService.getDoctors(TenantContext.requireCommunityId());
    }

    @PostMapping("/appointments")
    public AppointmentDto book(@AuthenticationPrincipal UserPrincipal principal, @Valid @RequestBody BookAppointmentRequest request) {
        return doctorService.book(TenantContext.requireCommunityId(), loggedInUserService.resolve(principal), request);
    }

    @GetMapping("/doctor/appointments")
    public List<AppointmentDto> getMyPatients(@AuthenticationPrincipal UserPrincipal principal) {
        return doctorService.getMyPatients(TenantContext.requireCommunityId(), principal.getId());
    }

    @PutMapping("/doctor/appointments/{uuid}/status")
    public AppointmentDto updateStatus(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID uuid, @Valid @RequestBody StatusRequest request) {
        return doctorService.updateStatus(TenantContext.requireCommunityId(), principal.getId(), uuid, request.status(), request.reason());
    }

    @GetMapping("/admin/doctors")
    @PreAuthorize(SOCIETY_ADMIN)
    public List<DoctorAdminView> getDoctorsForAdmin() {
        return doctorService.getDoctorsForAdmin(TenantContext.requireCommunityId());
    }

    @PostMapping("/admin/doctors")
    @PreAuthorize(SOCIETY_ADMIN)
    public DoctorAdminView addDoctor(@Valid @RequestBody AddDoctorRequest request) {
        return doctorService.addDoctor(TenantContext.requireCommunityId(), request);
    }

    public record VerifiedRequest(Boolean verified) {}

    @PutMapping("/admin/doctors/{doctorId}/verified")
    @PreAuthorize(SOCIETY_ADMIN)
    public DoctorAdminView setVerified(@PathVariable Long doctorId, @RequestParam(required = false) Boolean verified,
                                       @RequestBody(required = false) VerifiedRequest body) {
        // The Healthcare portal sends it in the body, older apps in the address.
        Boolean chosen = verified != null ? verified : body != null ? body.verified() : null;
        if (chosen == null) {
            throw new IllegalArgumentException("Say whether the doctor is verified.");
        }
        return doctorService.setVerified(TenantContext.requireCommunityId(), doctorId, chosen);
    }

    @PutMapping("/admin/doctors/{doctorId}/account")
    @PreAuthorize(SOCIETY_ADMIN)
    public DoctorAdminView linkAccount(@PathVariable Long doctorId, @RequestBody Map<String, String> body) {
        return doctorService.linkAccount(TenantContext.requireCommunityId(), doctorId, body.get("phone"));
    }

    @PutMapping("/admin/doctors/{doctorId}/hours")
    @PreAuthorize(SOCIETY_ADMIN)
    public DoctorAdminView setHours(@PathVariable Long doctorId, @Valid @RequestBody DoctorHoursRequest request) {
        return doctorService.setHours(TenantContext.requireCommunityId(), doctorId, request);
    }
}
