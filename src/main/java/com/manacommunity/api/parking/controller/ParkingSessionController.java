package com.manacommunity.api.parking.controller;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.parking.entity.ParkingSession;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.parking.entity.ParkingSlotBooking;
import com.manacommunity.api.parking.service.ParkingSessionService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static com.manacommunity.api.constants.PermissionConstants.MANAGE_PARKING;
import static com.manacommunity.api.constants.PermissionConstants.VIEW_PARKING;

@Tag(name = "Parking Sessions")
@RestController
@RequestMapping("/api/parking")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ParkingSessionController {

    private final ParkingSessionService sessionService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @PostMapping("/sessions/check-in")
    public ResponseEntity<ApiResponse<ParkingSession>> checkIn(
            @Valid @RequestBody CheckInRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser staff = requireStaff(principal, req.communityId, MANAGE_PARKING);
        ParkingSession session = sessionService.checkIn(
                req.communityId, req.slotId, req.vehicleNumber,
                req.sessionType != null ? req.sessionType : ParkingSession.SessionType.VISITOR,
                staff.getId());
        return ResponseEntity.ok(ApiResponse.ok(session));
    }

    @PostMapping("/sessions/{sessionId}/check-out")
    public ResponseEntity<ApiResponse<ParkingSession>> checkOut(
            @PathVariable Long sessionId,
            @RequestParam Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireStaff(principal, communityId, MANAGE_PARKING);
        ParkingSession session = sessionService.checkOut(sessionId, communityId);
        return ResponseEntity.ok(ApiResponse.ok(session));
    }

    @GetMapping("/sessions/active")
    public ResponseEntity<ApiResponse<List<ParkingSession>>> getActiveSessions(
            @RequestParam Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireStaff(principal, communityId, VIEW_PARKING);
        return ResponseEntity.ok(ApiResponse.ok(sessionService.getActiveSessions(communityId)));
    }

    @GetMapping("/sessions/active/summary")
    public ResponseEntity<ApiResponse<List<ParkingSessionSummary>>> getActiveSessionSummaries(
            @RequestParam Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireStaff(principal, communityId, VIEW_PARKING);
        return ResponseEntity.ok(ApiResponse.ok(sessionService.getActiveSessions(communityId).stream()
                .map(session -> new ParkingSessionSummary(session.getId(), session.getVehicleNumber(),
                        session.getEntryTime(), session.getSessionType(), session.getOverstayFlag(),
                        session.getSlot() == null ? null : session.getSlot().getId()))
                .toList()));
    }

    public record ParkingSessionSummary(Long id, String vehicleNumber, Instant entryTime,
                                        ParkingSession.SessionType sessionType, Boolean overstayFlag,
                                        Long slotId) {}

    private AppUser requireStaff(UserPrincipal principal, Long communityId, String permission) {
        AppUser user = requireCommunity(principal, communityId);
        CommunityStaff.require(user);
        permissionCheckService.requireAnyPermission(principal, permission);
        return user;
    }

    private AppUser requireCommunity(UserPrincipal principal, Long requestedCommunityId) {
        AppUser user = loggedInUserService.resolve(principal);
        Long activeCommunityId = CommunityStaff.communityOf(user);
        if (activeCommunityId == null || !activeCommunityId.equals(requestedCommunityId)) {
            throw new UnauthorizedActionException("Parking access requires the active community");
        }
        return user;
    }

    @PostMapping("/bookings")
    public ResponseEntity<ApiResponse<ParkingSlotBooking>> bookVisitorParking(
            @Valid @RequestBody SlotBookingRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser resident = requireCommunity(principal, req.communityId);
        ParkingSlotBooking booking = sessionService.bookVisitorParking(
                req.communityId, resident.getId(), req.slotId,
                req.guestName, req.guestVehicle,
                req.bookingDate, req.startTime, req.endTime);
        return ResponseEntity.ok(ApiResponse.ok(booking));
    }

    @DeleteMapping("/bookings/{bookingId}")
    public ResponseEntity<ApiResponse<Void>> cancelBooking(
            @PathVariable Long bookingId,
            @AuthenticationPrincipal UserPrincipal principal) {
        sessionService.cancelBooking(bookingId, principal.getId());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @GetMapping("/bookings/my")
    public ResponseEntity<ApiResponse<List<ParkingSlotBooking>>> myBookings(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(sessionService.getMyBookings(principal.getId())));
    }

    @Data
    public static class CheckInRequest {
        @NotNull Long communityId;
        Long slotId;
        @NotBlank @Size(max = 30) String vehicleNumber;
        ParkingSession.SessionType sessionType;
    }

    @Data
    public static class SlotBookingRequest {
        @NotNull Long communityId;
        @NotNull Long slotId;
        String guestName;
        String guestVehicle;
        @NotNull LocalDate bookingDate;
        @NotNull LocalTime startTime;
        @NotNull LocalTime endTime;
    }
}
