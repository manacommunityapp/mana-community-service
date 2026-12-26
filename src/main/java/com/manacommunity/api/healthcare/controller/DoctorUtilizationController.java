package com.manacommunity.api.healthcare.controller;

import com.manacommunity.api.healthcare.entity.DoctorSlotUtilization;
import com.manacommunity.api.healthcare.service.DoctorUtilizationService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import com.manacommunity.api.healthcare.security.HealthRecordAccess;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/healthcare/utilization")
@RequiredArgsConstructor
@PreAuthorize(HealthRecordAccess.OFFICE)
public class DoctorUtilizationController {

    private final DoctorUtilizationService utilizationService;

    @PostMapping
    public ResponseEntity<DoctorSlotUtilization> upsert(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(utilizationService.upsert(
            principal.getCommunityId(),
            Long.parseLong(body.get("doctorId").toString()),
            LocalDate.parse(body.get("slotDate").toString()),
            Integer.parseInt(body.get("totalSlots").toString()),
            Integer.parseInt(body.get("bookedSlots").toString()),
            Integer.parseInt(body.get("attendedSlots").toString()),
            Integer.parseInt(body.get("noShowSlots").toString()),
            Integer.parseInt(body.get("cancelledSlots").toString())
        ));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping
    public ResponseEntity<List<DoctorSlotUtilization>> getUtilization(
            @RequestParam(required = false) Long doctorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = principal != null ? principal.getCommunityId() : null;
        if (doctorId != null && from != null && to != null) {
            return ResponseEntity.ok(utilizationService.getForDoctor(cid, doctorId, from, to));
        }
        if (date != null) {
            return ResponseEntity.ok(utilizationService.getForDate(cid, date));
        }
        return ResponseEntity.ok(List.of());
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping("/doctor/{doctorId}")
    public ResponseEntity<List<DoctorSlotUtilization>> forDoctor(
            @PathVariable Long doctorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(utilizationService.getForDoctor(principal.getCommunityId(), doctorId, from, to));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping("/date")
    public ResponseEntity<List<DoctorSlotUtilization>> forDate(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(utilizationService.getForDate(principal.getCommunityId(), date));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> summary(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedCid = HealthRecordAccess.societyFor(principal, communityId);
        return ResponseEntity.ok(utilizationService.getSummary(scopedCid, from, to));
    }
}
