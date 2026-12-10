package com.manacommunity.api.hrm.service;

import com.manacommunity.api.access.biometric.BiometricEnums.BiometricPersonType;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.repository.HrAttendanceLogRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeShiftRepository;
import com.manacommunity.api.hrm.repository.HrTimeGuardAnomalyRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Evaluates biometric kiosk, GPS selfie, and contractor workforce punches for anomalies:
 * FACE_LIVENESS_FAILED, BUDDY_PUNCH_SUSPECTED, GEO_JUMP, AGENCY_QUOTA_EXCEEDED, OFF_SHIFT_ATTEMPT.
 */
@Slf4j
@Service
public class TimeGuardEvaluatorService {

    private static final double GEO_JUMP_MIN_DISTANCE_METRES = 2000.0;
    private static final double GEO_JUMP_MAX_SPEED_KMH = 120.0;
    private static final BigDecimal DEFAULT_SHIFT_HOURS = BigDecimal.valueOf(8);

    private final HrTimeGuardAnomalyRepository anomalyRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final HrAttendanceLogRepository attendanceLogRepository;
    private final HrEmployeeShiftRepository employeeShiftRepository;

    @Autowired(required = false)
    private com.manacommunity.platform.websocket.ClusterStompRedisPublisher stompRedisPublisher;

    @Autowired
    public TimeGuardEvaluatorService(
            HrTimeGuardAnomalyRepository anomalyRepository,
            @Autowired(required = false) SimpMessagingTemplate messagingTemplate,
            @Autowired(required = false) HrAttendanceLogRepository attendanceLogRepository,
            @Autowired(required = false) HrEmployeeShiftRepository employeeShiftRepository) {
        this.anomalyRepository = anomalyRepository;
        this.messagingTemplate = messagingTemplate;
        this.attendanceLogRepository = attendanceLogRepository;
        this.employeeShiftRepository = employeeShiftRepository;
    }

    public void evaluateBiometricAttempt(
            Long orgId,
            Long communityId,
            String personName,
            BiometricPersonType personType,
            String agencyName,
            String turnstileId,
            BigDecimal confidence,
            BigDecimal livenessScore,
            boolean live,
            boolean spoofDetected,
            Double latitude,
            Double longitude) {
        try {
            String role = personType != null ? personType.name() : "STAFF";
            if (spoofDetected || !live) {
                flagAnomaly(
                        orgId != null ? orgId : 1L,
                        communityId != null ? communityId : 1L,
                        "FACE_LIVENESS_FAILED",
                        "CRITICAL",
                        personName != null ? personName : "Unknown Subject",
                        role,
                        agencyName,
                        turnstileId,
                        livenessScore,
                        "Anti-spoofing engine rejected presentation attack or failed liveness verification (score=" + livenessScore + ").",
                        BigDecimal.valueOf(500.00),
                        latitude,
                        longitude
                );
                return;
            }

            if (confidence != null
                    && confidence.compareTo(BigDecimal.valueOf(0.65)) >= 0
                    && confidence.compareTo(BigDecimal.valueOf(0.80)) < 0) {
                flagAnomaly(
                        orgId != null ? orgId : 1L,
                        communityId != null ? communityId : 1L,
                        "BUDDY_PUNCH_SUSPECTED",
                        "CRITICAL",
                        personName != null ? personName : "Unknown Subject",
                        role,
                        agencyName,
                        turnstileId,
                        confidence,
                        "Borderline facial matching confidence (" + confidence + ") indicates potential proxy buddy-punching attempt.",
                        BigDecimal.valueOf(500.00),
                        latitude,
                        longitude
                );
            }
        } catch (Exception e) {
            log.warn("TimeGuard biometric evaluation non-blocking error: {}", e.getMessage());
        }
    }

    public void evaluateEmployeePunch(
            HrEmployee employee,
            String locationLabel,
            Double latitude,
            Double longitude,
            LocalDateTime eventTime) {
        if (employee == null || employee.getOrganization() == null) return;
        Long orgId = employee.getOrganization().getId();
        Long commId = employee.getOrganization().getCommunityId() != null ? employee.getOrganization().getCommunityId() : 1L;
        String fullName = (employee.getFirstName() + " " + (employee.getLastName() != null ? employee.getLastName() : "")).trim();

        try {
            // 1. Geo-jump check against last logged GPS punch
            if (latitude != null && longitude != null && attendanceLogRepository != null) {
                attendanceLogRepository.findTopByEmployeeIdOrderByEventTimeDesc(employee.getId())
                        .filter(prev -> prev.getLatitude() != null && prev.getLongitude() != null && prev.getEventTime() != null)
                        .ifPresent(prev -> {
                            long seconds = Math.max(1L, Duration.between(prev.getEventTime(), eventTime).getSeconds());
                            if (seconds <= 12 * 3600) {
                                double metres = AttendanceGeofence.metres(prev.getLatitude(), prev.getLongitude(), latitude, longitude);
                                double kmh = (metres / 1000.0) / (seconds / 3600.0);
                                if (metres > GEO_JUMP_MIN_DISTANCE_METRES && kmh > GEO_JUMP_MAX_SPEED_KMH) {
                                    flagAnomaly(
                                            orgId, commId, "GEO_JUMP", "CRITICAL", fullName, "EMPLOYEE", null,
                                            locationLabel, BigDecimal.ONE,
                                            String.format("Impossible travel detected: %.1f km in %ds (%.0f km/h) between punches.",
                                                    metres / 1000.0, seconds, kmh),
                                            BigDecimal.valueOf(600.00), latitude, longitude
                                    );
                                }
                            }
                        });
            }

            // 2. Off-shift attempt check (> 90 mins outside assigned shift bounds)
            if (employeeShiftRepository != null) {
                employeeShiftRepository.findByEmployeeIdAndShiftDate(employee.getId(), eventTime.toLocalDate())
                        .ifPresent(assigned -> {
                            HrShift shift = assigned.getShift();
                            if (shift != null && shift.getStartTime() != null && shift.getEndTime() != null) {
                                LocalTime t = eventTime.toLocalTime();
                                boolean overnight = shift.getEndTime().isBefore(shift.getStartTime());
                                if (!overnight) {
                                    LocalTime earliest = shift.getStartTime().minusMinutes(90);
                                    LocalTime latest = shift.getEndTime().plusMinutes(90);
                                    if (t.isBefore(earliest) || t.isAfter(latest)) {
                                        flagAnomaly(
                                                orgId, commId, "OFF_SHIFT_ATTEMPT", "WARNING", fullName, "EMPLOYEE", null,
                                                locationLabel, BigDecimal.ONE,
                                                "Punch at " + t + " is >90m outside assigned shift " + shift.getShiftName()
                                                        + " (" + shift.getStartTime() + "-" + shift.getEndTime() + ").",
                                                BigDecimal.valueOf(250.00), latitude, longitude
                                        );
                                    }
                                }
                            }
                        });
            }
        } catch (Exception e) {
            log.warn("TimeGuard employee evaluation non-blocking error: {}", e.getMessage());
        }
    }

    public void evaluateContractorQuota(
            HrContractorAgency agency,
            HrContractorWorker worker,
            int projectedOnDutyCount,
            String gateLocation) {
        if (agency == null || agency.getMaxHeadcountQuota() == null || agency.getMaxHeadcountQuota() <= 0) {
            return;
        }
        try {
            if (projectedOnDutyCount > agency.getMaxHeadcountQuota()) {
                BigDecimal rate = agency.getBillingRatePerHour() != null ? agency.getBillingRatePerHour() : BigDecimal.valueOf(180.00);
                BigDecimal estimatedLoss = rate.multiply(DEFAULT_SHIFT_HOURS);
                flagAnomaly(
                        agency.getOrganizationId(),
                        agency.getCommunityId(),
                        "AGENCY_QUOTA_EXCEEDED",
                        "WARNING",
                        worker != null ? worker.getFullName() : "Contractor Crew",
                        "VENDOR_WORKER",
                        agency.getAgencyName(),
                        gateLocation,
                        BigDecimal.ONE,
                        String.format("Agency %s reached %d active workers on site vs agreed quota of %d.",
                                agency.getAgencyName(), projectedOnDutyCount, agency.getMaxHeadcountQuota()),
                        estimatedLoss,
                        null,
                        null
                );
            }
        } catch (Exception e) {
            log.warn("TimeGuard quota evaluation non-blocking error: {}", e.getMessage());
        }
    }

    private void flagAnomaly(
            Long orgId, Long commId, String type, String severity,
            String personName, String personRole, String agencyName,
            String gateLocation, BigDecimal confidenceScore, String details,
            BigDecimal estimatedLossAmount, Double latitude, Double longitude) {

        String id = "anom_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        HrTimeGuardAnomaly anomaly = HrTimeGuardAnomaly.builder()
                .id(id)
                .organizationId(orgId)
                .communityId(commId)
                .anomalyType(type)
                .severity(severity)
                .personName(personName)
                .personRole(personRole)
                .agencyName(agencyName)
                .gateLocation(gateLocation != null ? gateLocation : "UNKNOWN_GATE")
                .confidenceScore(confidenceScore)
                .forensicDetails(details)
                .estimatedLossAmount(estimatedLossAmount != null ? estimatedLossAmount : BigDecimal.ZERO)
                .latitude(latitude)
                .longitude(longitude)
                .status("FLAGGED")
                .eventTimestamp(LocalDateTime.now())
                .build();

        HrTimeGuardAnomaly saved = anomalyRepository.save(anomaly);
        log.info("AI TimeGuard flagged anomaly: {} [{}] for {}", type, severity, personName);

        if ((stompRedisPublisher != null || messagingTemplate != null) && commId != null) {
            try {
                String timeGuardDest = "/topic/community/" + commId + "/timeguard";
                if (stompRedisPublisher != null) {
                    stompRedisPublisher.publishTopic(timeGuardDest, saved);
                } else {
                    messagingTemplate.convertAndSend(timeGuardDest, saved);
                }
            } catch (Exception ex) {
                log.debug("Could not push live TimeGuard anomaly alert via WebSocket: {}", ex.getMessage());
            }
        }
    }
}
