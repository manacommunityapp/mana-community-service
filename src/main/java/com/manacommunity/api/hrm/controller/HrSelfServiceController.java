package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.access.biometric.BiometricEnums;
import com.manacommunity.api.access.biometric.BiometricUserEnrollmentRepository;
import com.manacommunity.api.access.biometric.TrustedBiometricVerifier;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.repository.HrAttendanceZoneRepository;
import com.manacommunity.api.repository.CommunityRepository;
import org.springframework.beans.factory.ObjectProvider;
import com.manacommunity.api.hrm.entity.HrEmployeeDocument;
import com.manacommunity.api.hrm.entity.HrEmployeeShift;
import com.manacommunity.api.hrm.repository.HrEmployeeDocumentRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeShiftRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;

/**
 * The signed-in employee's own shifts and documents, across every organisation they work for
 * (Mana Field and Community HR screens). Only records of the caller's own employee profiles.
 */
@RestController
@RequestMapping("/api/v1/hr")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HrSelfServiceController {

    private final HrEmployeeRepository employeeRepository;
    private final HrEmployeeShiftRepository shiftRepository;
    private final HrEmployeeDocumentRepository documentRepository;
    private final LoggedInUserService loggedInUserService;
    private final ObjectProvider<TrustedBiometricVerifier> faceVerifier;
    private final ObjectProvider<BiometricUserEnrollmentRepository> enrollments;
    private final ObjectProvider<HrAttendanceZoneRepository> zones;
    private final CommunityRepository communityRepository;

    /**
     * What the punch screen should tell the member: whether selfies are face-matched, whether their face is
     * registered (an unregistered face is not checked), and whether a work zone limits where they can punch.
     */
    public record FaceCheckStatus(boolean faceCheckOn, boolean faceRegistered, boolean workZoneSet) {}

    @GetMapping("/attendance/face-check")
    public FaceCheckStatus faceCheck(@AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        TrustedBiometricVerifier verifier = faceVerifier.getIfAvailable();
        boolean on = verifier != null && verifier.isConfigured();
        BiometricUserEnrollmentRepository repo = enrollments.getIfAvailable();
        boolean registered = repo != null && repo.findByUserId(userId)
                .filter(e -> e.getEnrollmentStatus() == BiometricEnums.EnrollmentStatus.ENROLLED)
                .isPresent();
        boolean zoneSet = false;
        for (HrEmployee e : me(principal)) {
            Long communityId = e.getOrganization() == null ? null : e.getOrganization().getCommunityId();
            if (communityId == null) continue;
            HrAttendanceZoneRepository zoneRepo = zones.getIfAvailable();
            if (zoneRepo != null && !zoneRepo.findByCommunityIdAndIsActiveTrue(communityId).isEmpty()) { zoneSet = true; break; }
            boolean radius = communityRepository.findById(communityId)
                    .filter(c -> c.getAttendanceRadiusMeters() != null && c.getLatitude() != null && c.getLongitude() != null)
                    .isPresent();
            if (radius) { zoneSet = true; break; }
        }
        return new FaceCheckStatus(on, registered, zoneSet);
    }

    public record MyShift(Long id, Long employeeId, String employeeName, Long shiftId, String shiftName,
                          LocalDate shiftDate, LocalTime startTime, LocalTime endTime, int breakMinutes, String status) {}

    public record MyDocument(Long id, String documentType, String documentName, String fileUrl, LocalDate expiryDate,
                             boolean isVerified, LocalDateTime createdAt) {}

    private static String employeeName(HrEmployee e) {
        String name = ((e.getFirstName() == null ? "" : e.getFirstName()) + " " + (e.getLastName() == null ? "" : e.getLastName())).trim();
        return name.isEmpty() ? null : name;
    }

    private List<HrEmployee> me(UserPrincipal principal) {
        return employeeRepository.findByManaUserId(loggedInUserService.resolve(principal).getId());
    }

    @GetMapping("/shifts/my-schedule")
    public List<MyShift> mySchedule(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        if (to.isBefore(from)) throw new IllegalArgumentException("The end date is before the start date.");
        if (from.plusDays(92).isBefore(to)) throw new IllegalArgumentException("Ask for at most three months at a time.");
        return me(principal).stream()
                .flatMap(e -> shiftRepository.findByEmployeeIdAndShiftDateBetween(e.getId(), from, to).stream())
                .sorted(Comparator.comparing(HrEmployeeShift::getShiftDate))
                .map(s -> new MyShift(s.getId(), s.getEmployee().getId(), employeeName(s.getEmployee()),
                        s.getShift() != null ? s.getShift().getId() : null,
                        s.getShift() != null ? s.getShift().getShiftName() : null,
                        s.getShiftDate(),
                        s.getShift() != null ? s.getShift().getStartTime() : null,
                        s.getShift() != null ? s.getShift().getEndTime() : null,
                        s.getShift() != null && s.getShift().getBreakMinutes() != null ? s.getShift().getBreakMinutes() : 0,
                        s.getStatus() != null ? s.getStatus().name() : null))
                .toList();
    }

    @GetMapping("/employees/me/documents")
    public List<MyDocument> myDocuments(@AuthenticationPrincipal UserPrincipal principal) {
        return me(principal).stream()
                .flatMap(e -> documentRepository.findByEmployeeId(e.getId()).stream())
                .sorted(Comparator.comparing(HrEmployeeDocument::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(d -> new MyDocument(d.getId(), d.getDocumentType(), d.getDocumentName(), d.getFileUrl(),
                        d.getExpiryDate(), Boolean.TRUE.equals(d.getIsVerified()), d.getCreatedAt()))
                .toList();
    }
}
