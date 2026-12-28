package com.manacommunity.api.devices;

import com.manacommunity.api.devices.CommunityDeviceDtos.*;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

/**
 * Clubhouse counters and lobby displays.
 *
 * <p>{@code /status} and {@code /display/feed} are open in SecurityConfig: the tablet proves
 * itself with {@code X-Device-Id} and {@code X-Device-Secret}, so a lobby display never holds
 * a staff session.
 */
@RestController
@RequestMapping("/api/v1/devices")
@RequiredArgsConstructor
public class CommunityDeviceController {

    static final String ADMIN_ROLES =
            "hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','SECRETARY','PRESIDENT','FACILITY_MANAGER','FACILITY_ADMIN')";

    /** Who may set up a counter: anyone who runs the clubhouse desk, guards included. */
    static final Set<String> COUNTER_ROLES = Set.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "ESTATE_MANAGER",
            "SECRETARY", "PRESIDENT", "FACILITY_MANAGER", "FACILITY_ADMIN", "BOOKINGS_ADMIN", "MANAGER", "STAFF",
            "GUARD", "SECURITY", "SECURITY_GUARD", "SECURITY_STAFF");
    /** Who may set up a lobby display: the society's management only. */
    static final Set<String> DISPLAY_ROLES = Set.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "ESTATE_MANAGER",
            "SECRETARY", "PRESIDENT", "FACILITY_MANAGER", "FACILITY_ADMIN", "MANAGER");

    private final CommunityDeviceService service;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/register")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<RegisterDeviceResponse> register(
            @RequestBody RegisterDeviceRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        String kind = CommunityDeviceService.normaliseKind(request.kind());
        Set<String> allowed = CommunityDevice.LOBBY_DISPLAY.equals(kind) ? DISPLAY_ROLES : COUNTER_ROLES;
        if (!holdsAny(principal, allowed)) {
            throw new UnauthorizedActionException("Your role cannot set up this kind of tablet");
        }
        return ResponseEntity.ok(service.register(loggedInUserService.resolve(principal), request));
    }

    @GetMapping("/status")
    public ResponseEntity<DeviceStatusDto> status(
            @RequestHeader(value = "X-Device-Id", required = false) String deviceId,
            @RequestHeader(value = "X-Device-Secret", required = false) String secret) {
        return ResponseEntity.ok(service.status(deviceId, secret));
    }

    @GetMapping("/display/feed")
    public ResponseEntity<DisplayFeedDto> displayFeed(
            @RequestHeader(value = "X-Device-Id", required = false) String deviceId,
            @RequestHeader(value = "X-Device-Secret", required = false) String secret) {
        return ResponseEntity.ok(service.displayFeed(deviceId, secret));
    }

    @GetMapping
    @PreAuthorize(ADMIN_ROLES)
    public ResponseEntity<List<DeviceDto>> list(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.list(communityId(principal)));
    }

    @PutMapping("/{id}/approve")
    @PreAuthorize(ADMIN_ROLES)
    public ResponseEntity<DeviceDto> approve(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.approve(communityId(principal), id, principal.getId()));
    }

    @PutMapping("/{id}/blocked")
    @PreAuthorize(ADMIN_ROLES)
    public ResponseEntity<DeviceDto> setBlocked(
            @PathVariable Long id,
            @RequestBody BlockRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.setBlocked(communityId(principal), id, request.blocked(), principal.getId()));
    }

    @PutMapping("/{id}/label")
    @PreAuthorize(ADMIN_ROLES)
    public ResponseEntity<DeviceDto> rename(
            @PathVariable Long id,
            @RequestBody LabelRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.rename(communityId(principal), id, request.label()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(ADMIN_ROLES)
    public ResponseEntity<Void> remove(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        service.remove(communityId(principal), id);
        return ResponseEntity.noContent().build();
    }

    private Long communityId(UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null) throw new InvalidInputException("Your account is not linked to a society");
        return user.getCommunity().getId();
    }

    static boolean holdsAny(UserPrincipal principal, Set<String> roles) {
        if (principal == null || principal.getAuthorities() == null) return false;
        return principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                .anyMatch(roles::contains);
    }
}
