package com.manacommunity.api.booking.controller;

import com.manacommunity.api.booking.entity.AmenityBlock;
import com.manacommunity.api.booking.entity.BookingInvite;
import com.manacommunity.api.booking.service.AmenityBlockService;
import com.manacommunity.api.booking.service.BookingInviteService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Who may book amenities (the office's blocks) and who joins a booking (invitations). */
@RestController
@RequestMapping("/api/amenity-access")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class AmenityAccessController {

    private final AmenityBlockService blocks;
    private final BookingInviteService invites;
    private final LoggedInUserService loggedInUserService;

    public record InviteRequest(Long bookingId, List<Long> residentIds) {
    }

    public record RespondRequest(boolean accept) {
    }

    @GetMapping("/blocks")
    public List<AmenityBlock> blocks(@AuthenticationPrincipal UserPrincipal principal) {
        return blocks.list(loggedInUserService.resolve(principal));
    }

    @PostMapping("/blocks")
    public ResponseEntity<AmenityBlock> block(@RequestBody AmenityBlockService.Input input, @AuthenticationPrincipal UserPrincipal principal) {
        AppUser office = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(blocks.block(office, input, LocalDate.now()));
    }

    @PutMapping("/blocks/{id}/lift")
    public AmenityBlock lift(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return blocks.lift(loggedInUserService.resolve(principal), id);
    }

    @PostMapping("/invites")
    public ResponseEntity<List<BookingInvite>> invite(@RequestBody InviteRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        AppUser host = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(invites.invite(host, request.bookingId(), request.residentIds(), LocalDate.now()));
    }

    @GetMapping("/invites/booking/{bookingId}")
    public List<BookingInvite> forBooking(@PathVariable Long bookingId, @AuthenticationPrincipal UserPrincipal principal) {
        return invites.forBooking(loggedInUserService.resolve(principal), bookingId);
    }

    @GetMapping("/invites/mine")
    public List<BookingInviteService.InviteView> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return invites.mine(loggedInUserService.resolve(principal));
    }

    @PutMapping("/invites/{id}/respond")
    public BookingInvite respond(@PathVariable Long id, @RequestBody RespondRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return invites.respond(loggedInUserService.resolve(principal), id, request.accept());
    }
}
