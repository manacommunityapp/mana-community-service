package com.manacommunity.api.sports.controller;

import com.manacommunity.api.sports.dto.CreatePartnerRequestRequest;
import com.manacommunity.api.sports.dto.PartnerPoolEntryResponse;
import com.manacommunity.api.sports.dto.PartnerRequestResponse;
import com.manacommunity.api.sports.dto.PartnerRequestSummaryResponse;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsPartnerRequest;
import com.manacommunity.api.sports.service.SportsPartnerRequestService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.LoggedInUserService.ResolvedUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_EVENT_REGISTRATIONS;
import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_EVENT_REGISTRATIONS;
import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_SPORTS_MAIN;

/**
 * Open partner pool and pairing requests for doubles events.
 *
 * <p>Players opt into the pool per registration, browse other entries in an event,
 * and ask to pair. The pool owner accepts or declines; accepting binds the partner
 * exactly like a direct nomination, so existing registration/analytics flows keep
 * working unchanged.</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/sports/partner-pool")
@RequiredArgsConstructor
public class SportsPartnerRequestController {

    private final SportsPartnerRequestService partnerRequestService;
    private final PermissionCheckService permissionCheckService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/events/{eventId}")
    @Transactional(readOnly = true)
    public ResponseEntity<List<PartnerPoolEntryResponse>> getOpenPool(
            @PathVariable Long eventId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        List<PartnerPoolEntryResponse> entries = partnerRequestService.getOpenPartnerPool(eventId, ctx.userId()).stream()
                .map(this::toPoolEntry)
                .toList();
        return ResponseEntity.ok(entries);
    }

    @PutMapping("/registrations/{registrationId}/looking")
    @Transactional
    public ResponseEntity<PartnerPoolEntryResponse> setLookingForPartner(
            @PathVariable Long registrationId,
            @RequestParam boolean value,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean admin = isAdmin(principal);
        SportsEventRegistration reg = partnerRequestService.setLookingForPartner(registrationId, ctx.userId(), admin, value);
        return ResponseEntity.ok(toPoolEntry(new SportsPartnerRequestService.PartnerPoolEntryView(reg, 0, false)));
    }

    @PostMapping("/requests")
    @Transactional
    public ResponseEntity<PartnerRequestResponse> createRequest(
            @Valid @RequestBody CreatePartnerRequestRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        SportsPartnerRequest request = partnerRequestService.createRequest(
                body.getTargetRegistrationId(),
                ctx.userId(),
                body.getRequesterFamilyMemberId(),
                body.getMessage());
        return ResponseEntity.ok(toResponse(request, ctx.userId()));
    }

    @GetMapping("/requests/mine")
    @Transactional(readOnly = true)
    public ResponseEntity<List<PartnerRequestResponse>> getMyRequests(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(partnerRequestService.getRequestsForUser(ctx.userId()).stream()
                .map(request -> toResponse(request, ctx.userId()))
                .toList());
    }

    @GetMapping("/requests/event/{eventId}")
    @Transactional(readOnly = true)
    public ResponseEntity<List<PartnerRequestResponse>> getEventRequests(
            @PathVariable Long eventId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(partnerRequestService.getRequestsForEvent(eventId).stream()
                .map(request -> toResponse(request, ctx.userId()))
                .toList());
    }

    /**
     * Per-event request counts for the analytics dashboard. Accepts a comma-separated
     * {@code eventIds} list; events without requests are simply omitted.
     */
    @GetMapping("/requests/summary")
    @Transactional(readOnly = true)
    public ResponseEntity<List<PartnerRequestSummaryResponse>> getRequestSummary(
            @RequestParam(required = false) List<Long> eventIds,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        return ResponseEntity.ok(partnerRequestService.getRequestSummary(eventIds).stream()
                .map(view -> PartnerRequestSummaryResponse.builder()
                        .eventId(view.eventId())
                        .pendingRequests(view.pendingRequests())
                        .acceptedRequests(view.acceptedRequests())
                        .declinedRequests(view.declinedRequests())
                        .cancelledRequests(view.cancelledRequests())
                        .expiredRequests(view.expiredRequests())
                        .totalRequests(view.pendingRequests() + view.acceptedRequests()
                                + view.declinedRequests() + view.cancelledRequests() + view.expiredRequests())
                        .build())
                .toList());
    }

    @PutMapping("/requests/{requestId}/respond")
    @Transactional
    public ResponseEntity<PartnerRequestResponse> respond(
            @PathVariable Long requestId,
            @RequestParam boolean accept,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        SportsPartnerRequest request = partnerRequestService.respond(
                requestId, ctx.userId(), isAdmin(principal), accept, reason);
        return ResponseEntity.ok(toResponse(request, ctx.userId()));
    }

    @PutMapping("/requests/{requestId}/cancel")
    @Transactional
    public ResponseEntity<PartnerRequestResponse> cancel(
            @PathVariable Long requestId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        SportsPartnerRequest request = partnerRequestService.cancel(requestId, ctx.userId(), isAdmin(principal));
        return ResponseEntity.ok(toResponse(request, ctx.userId()));
    }

    // ── Mappers ──────────────────────────────────────────────────────────────

    private boolean isAdmin(UserPrincipal principal) {
        return permissionCheckService.hasAnyPermission(principal, CREATE_EDIT_EVENT_REGISTRATIONS, CREATE_EDIT_SPORTS_MAIN);
    }

    private PartnerPoolEntryResponse toPoolEntry(SportsPartnerRequestService.PartnerPoolEntryView view) {
        SportsEventRegistration reg = view.registration();
        String playerName = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                ? reg.getPlayerName()
                : (reg.getUser() != null ? reg.getUser().getFullName()
                : reg.getFamilyMember() != null ? reg.getFamilyMember().getName() : "Player");
        String flat = reg.getUser() != null
                ? com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        reg.getUser().getBlock(),
                        reg.getFlatNumber() != null && !reg.getFlatNumber().isBlank()
                                ? reg.getFlatNumber() : reg.getUser().getFlatNo())
                : com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(null, reg.getFlatNumber());
        String gender = reg.getFamilyMember() != null ? reg.getFamilyMember().getGender()
                : (reg.getUser() != null ? reg.getUser().getGender() : null);

        return PartnerPoolEntryResponse.builder()
                .registrationId(reg.getId())
                .eventId(reg.getEvent() != null ? reg.getEvent().getId() : null)
                .eventName(reg.getEvent() != null ? reg.getEvent().getName() : null)
                .sportName(reg.getEvent() != null && reg.getEvent().getSport() != null ? reg.getEvent().getSport().getName() : null)
                .playerName(playerName)
                .flatNumber(flat)
                .gender(gender)
                .age(reg.getAge())
                .categoryName(reg.getCategory() != null ? reg.getCategory().getName() : null)
                .matchType(reg.getMatchType() != null ? reg.getMatchType().name() : null)
                .registeredAt(reg.getRegisteredAt())
                .pendingRequests(view.pendingRequests())
                .requestSent(view.requestSent())
                .build();
    }

    private PartnerRequestResponse toResponse(SportsPartnerRequest request, Long viewerId) {
        SportsEventRegistration target = request.getTargetRegistration();
        String targetName = target != null
                ? (target.getPlayerName() != null && !target.getPlayerName().isBlank() ? target.getPlayerName()
                : target.getUser() != null ? target.getUser().getFullName()
                : target.getFamilyMember() != null ? target.getFamilyMember().getName() : "Player")
                : "Player";
        String targetGender = target != null
                ? (target.getFamilyMember() != null ? target.getFamilyMember().getGender()
                : target.getUser() != null ? target.getUser().getGender() : null)
                : null;
        String targetFlat = target != null && target.getUser() != null
                ? com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        target.getUser().getBlock(),
                        target.getFlatNumber() != null && !target.getFlatNumber().isBlank()
                                ? target.getFlatNumber() : target.getUser().getFlatNo())
                : (target != null ? com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(null, target.getFlatNumber()) : null);

        boolean requesterIsFamily = request.getRequesterFamilyMember() != null;
        String requesterName = requesterIsFamily
                ? request.getRequesterFamilyMember().getName()
                : (request.getRequester() != null ? request.getRequester().getFullName() : "Player");
        String requesterGender = requesterIsFamily
                ? request.getRequesterFamilyMember().getGender()
                : (request.getRequester() != null ? request.getRequester().getGender() : null);
        Long requesterFamilyOwnerId = requesterIsFamily && request.getRequesterFamilyMember().getUser() != null
                ? request.getRequesterFamilyMember().getUser().getId() : null;
        Long requesterUserId = request.getRequester() != null ? request.getRequester().getId() : requesterFamilyOwnerId;

        String requesterFlat = null;
        if (request.getRequester() != null) {
            requesterFlat = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                    request.getRequester().getBlock(), request.getRequester().getFlatNo());
        } else if (requesterFamilyOwnerId != null && request.getRequesterFamilyMember().getUser() != null) {
            requesterFlat = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                    request.getRequesterFamilyMember().getUser().getBlock(),
                    request.getRequesterFamilyMember().getUser().getFlatNo());
        }

        boolean outgoing = viewerId != null && viewerId.equals(requesterUserId);
        boolean poolOwner = viewerId != null && target != null && (
                (target.getUser() != null && viewerId.equals(target.getUser().getId()))
                || (target.getFamilyMember() != null && target.getFamilyMember().getUser() != null
                    && viewerId.equals(target.getFamilyMember().getUser().getId())));
        boolean pending = request.getStatus() == SportsPartnerRequest.PartnerRequestStatus.REQUESTED;

        return PartnerRequestResponse.builder()
                .id(request.getId())
                .eventId(request.getEvent() != null ? request.getEvent().getId() : null)
                .eventName(request.getEvent() != null ? request.getEvent().getName() : null)
                .sportName(request.getEvent() != null && request.getEvent().getSport() != null
                        ? request.getEvent().getSport().getName() : null)
                .targetRegistrationId(target != null ? target.getId() : null)
                .targetPlayerName(targetName)
                .targetFlatNumber(targetFlat)
                .targetGender(targetGender)
                .requesterUserId(requesterUserId)
                .requesterFamilyMemberId(requesterIsFamily ? request.getRequesterFamilyMember().getId() : null)
                .requesterName(requesterName)
                .requesterFlatNumber(requesterFlat)
                .requesterGender(requesterGender)
                .requesterIsFamilyMember(requesterIsFamily)
                .message(request.getMessage())
                .status(request.getStatus() != null ? request.getStatus().name() : null)
                .declineReason(request.getDeclineReason())
                .createdAt(request.getCreatedAt())
                .respondedAt(request.getRespondedAt())
                .expiresAt(request.getExpiresAt())
                .canRespond(poolOwner && pending)
                .canCancel(outgoing && pending)
                .outgoing(outgoing)
                .build();
    }
}
