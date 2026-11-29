package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.enums.AttendancePunchSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UnifiedAttendancePunchService {

    private final CheckpointQrAttendanceService qrService;
    private final GpsAttendanceService gpsService;

    public enum PunchResult { ACCEPTED, PENDING_REVIEW, REJECTED }

    public PunchResult recordPunch(Long staffId, Long communityId, AttendancePunchSource source,
                                   PunchContext ctx) {
        switch (source) {
            case BIOMETRIC:
            case MANUAL_SUPERVISOR:
                return PunchResult.ACCEPTED;
            case QR_CHECKPOINT:
                return qrService.validateToken(ctx.qrToken) ? PunchResult.ACCEPTED : PunchResult.REJECTED;
            case GPS:
                GpsAttendanceService.ValidationResult result = gpsService.validateGpsPunch(
                        staffId, communityId,
                        ctx.latitude, ctx.longitude,
                        ctx.centerLatitude, ctx.centerLongitude,
                        ctx.isMockLocation, ctx.faceSimilarity);
                return result.accepted ? PunchResult.ACCEPTED : PunchResult.REJECTED;
            case OFFLINE_SYNC:
                return PunchResult.PENDING_REVIEW;
            default:
                return PunchResult.REJECTED;
        }
    }

    public static class PunchContext {
        public final String qrToken;
        public final double latitude, longitude, centerLatitude, centerLongitude;
        public final boolean isMockLocation;
        public final double faceSimilarity;

        public PunchContext(String qrToken, double latitude, double longitude,
                            double centerLatitude, double centerLongitude,
                            boolean isMockLocation, double faceSimilarity) {
            this.qrToken = qrToken;
            this.latitude = latitude;
            this.longitude = longitude;
            this.centerLatitude = centerLatitude;
            this.centerLongitude = centerLongitude;
            this.isMockLocation = isMockLocation;
            this.faceSimilarity = faceSimilarity;
        }
    }
}
