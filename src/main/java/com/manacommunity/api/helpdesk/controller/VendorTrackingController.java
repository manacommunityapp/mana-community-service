package com.manacommunity.api.helpdesk.controller;

import com.manacommunity.api.helpdesk.entity.VendorTrackingSession;
import com.manacommunity.api.helpdesk.repository.VendorTrackingSessionRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/helpdesk/tracking")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Slf4j
public class VendorTrackingController {

    private final VendorTrackingSessionRepository repo;
    private final LoggedInUserService loggedInUserService;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.websocket.ClusterStompRedisPublisher stompRedisPublisher;

    /**
     * Returns the vendor's last known location for a booking, scoped to caller's community.
     */
    @GetMapping("/{bookingId}")
    public ResponseEntity<Map<String, Object>> getLastLocation(
            @PathVariable Long bookingId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long callerCommunityId = caller.getCommunity() != null ? caller.getCommunity().getId() : null;
        return repo.findLatestByBookingId(bookingId)
                .map(t -> {
                    if (!caller.hasRole("SUPER_ADMIN") && t.getCommunityId() != null
                            && !t.getCommunityId().equals(callerCommunityId)) {
                        throw new AccessDeniedException("Cross-community tracking access denied");
                    }
                    return ResponseEntity.ok(Map.<String, Object>of(
                            "latitude", t.getLatitude(),
                            "longitude", t.getLongitude(),
                            "accuracy", t.getAccuracy() != null ? t.getAccuracy() : 0.0,
                            "recordedAt", t.getRecordedAt().toString()
                    ));
                })
                .orElse(ResponseEntity.ok(Map.of("message", "No location data yet")));
    }

    /**
     * Vendor/technician pushes their current GPS coordinates.
     */
    @PostMapping("/update")
    @PreAuthorize("hasAnyRole('VENDOR','STAFF','TECHNICIAN','ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<VendorTrackingSession> updateLocation(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody LocationUpdateRequest request) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required to update vendor GPS location");
        }
        AppUser caller = loggedInUserService.resolve(principal);
        VendorTrackingSession session = repo.save(VendorTrackingSession.builder()
                .communityId(caller.getCommunity() != null ? caller.getCommunity().getId() : 0L)
                .bookingId(request.getBookingId())
                .vendorId(caller.getId())
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .accuracy(request.getAccuracy())
                .build());

        // Broadcast real-time GPS coordinates to resident subscriber topic
        try {
            String trackingDest = "/topic/helpdesk/tracking/" + request.getBookingId();
            Map<String, Object> trackingPayload = Map.of(
                    "bookingId", request.getBookingId(),
                    "vendorId", caller.getId(),
                    "latitude", request.getLatitude(),
                    "longitude", request.getLongitude(),
                    "accuracy", request.getAccuracy() != null ? request.getAccuracy() : 0.0,
                    "recordedAt", session.getRecordedAt().toString()
            );
            if (stompRedisPublisher != null) {
                stompRedisPublisher.publishTopic(trackingDest, trackingPayload);
            } else {
                SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
                if (template != null) {
                    template.convertAndSend(trackingDest, trackingPayload);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to broadcast live vendor GPS over WebSocket: {}", e.getMessage());
        }

        return ResponseEntity.ok(session);
    }

    @Data
    public static class LocationUpdateRequest {
        private Long bookingId;
        private Double latitude;
        private Double longitude;
        private Double accuracy;
    }
}
