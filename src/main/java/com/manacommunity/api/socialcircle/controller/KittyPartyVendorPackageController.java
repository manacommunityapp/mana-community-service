package com.manacommunity.api.socialcircle.controller;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.socialcircle.dto.KittyPartyVendorPackageDtos.*;
import com.manacommunity.api.socialcircle.service.KittyPartyAuthorizationService;
import com.manacommunity.api.socialcircle.service.KittyPartyVendorPackageService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/kitty-circles")
@RequiredArgsConstructor
public class KittyPartyVendorPackageController {

    private final KittyPartyVendorPackageService packageService;
    private final KittyPartyAuthorizationService authorizationService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/{circleId}/vendor-packages")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<VendorPackageResponse>> getPackages(
            @PathVariable Long circleId,
            @RequestParam(required = false) String category,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        authorizationService.assertCircleMember(circleId, user.getId());
        return ResponseEntity.ok(packageService.getPackagesForCircle(circleId, category));
    }

    @PostMapping("/vendor-packages/inquire")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> inquirePackage(
            @Valid @RequestBody InquireVendorPackageRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(packageService.inquirePackage(user, request));
    }

    @PostMapping("/{circleId}/vendor-packages/{packageId}/book")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<VendorBookingResponse> bookPackage(
            @PathVariable Long circleId,
            @PathVariable Long packageId,
            @Valid @RequestBody(required = false) CreateVendorBookingRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(packageService.createBooking(circleId, packageId, user, request));
    }

    @GetMapping("/{circleId}/vendor-bookings")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<VendorBookingResponse>> getCircleBookings(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(packageService.getBookingsForCircle(circleId, user));
    }

    @GetMapping("/vendor-bookings/{bookingId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<VendorBookingResponse> getBooking(
            @PathVariable Long bookingId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(packageService.getBooking(bookingId, user));
    }
}
