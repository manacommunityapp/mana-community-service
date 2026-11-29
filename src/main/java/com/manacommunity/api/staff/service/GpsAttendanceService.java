package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.enums.AnomalyType;
import com.manacommunity.api.staff.entity.AttendanceAnomaly;
import com.manacommunity.api.staff.repository.AttendanceAnomalyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class GpsAttendanceService {

    private static final double GEOFENCE_RADIUS_METERS = 100.0;
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;
    private static final double FACE_SIMILARITY_THRESHOLD = 0.85;

    private final AttendanceAnomalyRepository anomalyRepository;

    @Transactional
    public ValidationResult validateGpsPunch(Long staffId, Long communityId,
                                              double punchLat, double punchLon,
                                              double centerLat, double centerLon,
                                              boolean isMockLocation,
                                              double faceSimilarity) {
        if (isMockLocation) {
            flagAnomaly(staffId, communityId, AnomalyType.MOCK_LOCATION_DETECTED, "HIGH",
                    "Mock location API flag set during GPS punch");
            return new ValidationResult(false, "Mock location detected");
        }
        double distance = haversineMeters(punchLat, punchLon, centerLat, centerLon);
        if (distance > GEOFENCE_RADIUS_METERS) {
            return new ValidationResult(false, "Outside geofence (" + (int) distance + "m)");
        }
        if (faceSimilarity < FACE_SIMILARITY_THRESHOLD) {
            flagAnomaly(staffId, communityId, AnomalyType.FACE_SIMILARITY_LOW, "MEDIUM",
                    "Face similarity " + faceSimilarity + " below threshold " + FACE_SIMILARITY_THRESHOLD);
            return new ValidationResult(false, "Face verification failed");
        }
        return new ValidationResult(true, null);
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

    private double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return EARTH_RADIUS_METERS * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public static class ValidationResult {
        public final boolean accepted;
        public final String reason;
        public ValidationResult(boolean accepted, String reason) {
            this.accepted = accepted;
            this.reason = reason;
        }
    }
}
