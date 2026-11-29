package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.entity.AttendanceAnomaly;
import com.manacommunity.api.staff.enums.AnomalyType;
import com.manacommunity.api.staff.repository.AttendanceAnomalyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AttendanceAnomalyDetector {

    private final AttendanceAnomalyRepository anomalyRepository;

    @Transactional
    public void checkVelocityViolation(Long staffId, Long communityId,
                                        Long lastCommunityId, LocalDateTime lastPunchTime) {
        if (!communityId.equals(lastCommunityId) && lastPunchTime != null) {
            long minutesSinceLast = java.time.Duration.between(lastPunchTime, LocalDateTime.now()).toMinutes();
            if (minutesSinceLast < 10) {
                flagAnomaly(staffId, communityId, AnomalyType.VELOCITY_VIOLATION, "HIGH",
                        "Punch in different community " + minutesSinceLast + " min after last punch in community " + lastCommunityId);
            }
        }
    }

    @Transactional
    public void recordOfflinePunchPendingReview(Long staffId, Long communityId, Long attendancePunchId, String details) {
        AttendanceAnomaly anomaly = new AttendanceAnomaly();
        anomaly.setStaffId(staffId);
        anomaly.setCommunityId(communityId);
        anomaly.setAnomalyType(AnomalyType.OFFLINE_SYNC_PENDING_REVIEW);
        anomaly.setSeverity("LOW");
        anomaly.setDetails(details);
        anomaly.setAttendancePunchId(attendancePunchId);
        anomaly.setStatus("FLAGGED");
        anomaly.setFlaggedAt(LocalDateTime.now());
        anomalyRepository.save(anomaly);
    }

    @Transactional
    public void checkOfflineSyncExcessive(Long staffId, Long communityId) {
        List<AttendanceAnomaly> pending = anomalyRepository.findPendingOfflinePunches(staffId, AnomalyType.OFFLINE_SYNC_PENDING_REVIEW);
        if (pending.size() >= 5) {
            flagAnomaly(staffId, communityId, AnomalyType.OFFLINE_SYNC_EXCESSIVE, "MEDIUM",
                    "Excessive offline syncs: " + pending.size() + " pending review");
        }
    }

    private void flagAnomaly(Long staffId, Long communityId, AnomalyType type, String severity, String details) {
        AttendanceAnomaly anomaly = new AttendanceAnomaly();
        anomaly.setStaffId(staffId);
        anomaly.setCommunityId(communityId);
        anomaly.setAnomalyType(type);
        anomaly.setSeverity(severity);
        anomaly.setDetails(details);
        anomaly.setStatus("FLAGGED");
        anomaly.setFlaggedAt(LocalDateTime.now());
        anomalyRepository.save(anomaly);
    }
}
