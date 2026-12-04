package com.manacommunity.api.helpdesk.controller;

import com.manacommunity.api.helpdesk.dto.*;
import com.manacommunity.api.helpdesk.service.TicketService;
import com.manacommunity.api.serviceplatform.service.WorkOrderService;
import com.manacommunity.api.serviceplatform.dto.response.WorkOrderResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Resident-facing helpdesk overview and ticket endpoints at /api/helpdesk.
 */
@RestController
@RequestMapping("/api/helpdesk")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class HelpdeskController {

    public record StatusUpdateRequest(@NotBlank @Size(max = 30) String status,
                                      @Size(max = 2000) String remarks) {}
    public record AssignmentRequest(@NotNull @Positive Long assigneeId) {}
    public record ScheduleRequest(@NotBlank String scheduledAt) {}
    public record CommentRequest(@NotBlank @Size(max = 5000) String message) {}

    private final TicketService ticketService;
    private final WorkOrderService workOrderService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<Page<TicketResponse>> getCommunityTickets(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        Long cId = communityId(currentUser, communityId);
        return ResponseEntity.ok(ticketService.getCommunityTickets(cId, status, boundedPage(page, size)));
    }

    @GetMapping("/open")
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<Page<TicketResponse>> getOpenTickets(
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        Long cId = communityId(currentUser, communityId);
        return ResponseEntity.ok(ticketService.getOpenTickets(cId, boundedPage(page, size)));
    }

    @GetMapping({"/my", "/mine"})
    public ResponseEntity<Page<TicketResponse>> getMyTickets(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        requireUser(currentUser);
        return ResponseEntity.ok(ticketService.getMyTickets(currentUser.getId(), boundedPage(page, size)));
    }

    @GetMapping("/{id:[0-9]+}")
    public ResponseEntity<TicketResponse> getById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.getById(id, currentUser));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('Create Ticket')")
    public ResponseEntity<TicketResponse> create(
            @Valid @RequestBody TicketRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return new ResponseEntity<>(ticketService.create(req, currentUser, currentUser != null ? currentUser.getCommunity() : null), HttpStatus.CREATED);
    }

    @PostMapping({"/ai-classify", "/tickets/ai-classify"})
    public ResponseEntity<HelpdeskAiDtos.AiClassificationResult> classifyAi(
            @Valid @RequestBody HelpdeskAiDtos.AiClassificationRequest req) {
        return ResponseEntity.ok(ticketService.classifyAi(req));
    }

    @PostMapping({"/{id:[0-9]+}/resolve", "/tickets/{id:[0-9]+}/resolve"})
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<TicketResponse> resolveTicket(
            @PathVariable Long id,
            @Valid @RequestBody HelpdeskAiDtos.TicketResolutionRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.resolveTicket(id, req, currentUser));
    }

    @PostMapping({"/{id:[0-9]+}/reopen", "/tickets/{id:[0-9]+}/reopen"})
    public ResponseEntity<TicketResponse> reopenTicket(
            @PathVariable Long id,
            @Valid @RequestBody HelpdeskAiDtos.TicketReopenRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.reopenTicket(id, req, currentUser));
    }

    @PostMapping({"/{id:[0-9]+}/feedback", "/tickets/{id:[0-9]+}/feedback"})
    public ResponseEntity<TicketResponse> submitFeedback(
            @PathVariable Long id,
            @Valid @RequestBody TicketFeedbackRequest feedback,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.submitResidentFeedback(id, feedback, currentUser));
    }

    @RequestMapping(value = {"/{id:[0-9]+}/status", "/tickets/{id:[0-9]+}/status"}, method = {RequestMethod.PATCH, RequestMethod.PUT})
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<TicketResponse> updateStatus(
            @PathVariable Long id,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String remarks,
            @Valid @RequestBody(required = false) StatusUpdateRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        String resolvedStatus = status != null ? status : (body != null ? body.status() : null);
        if (resolvedStatus == null || resolvedStatus.isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "status is required");
        }
        String resolvedRemarks = remarks != null ? remarks : (body != null ? body.remarks() : null);
        return ResponseEntity.ok(ticketService.updateStatus(id, resolvedStatus, resolvedRemarks, currentUser));
    }

    @PatchMapping("/{id:[0-9]+}/schedule")
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<TicketResponse> scheduleTicket(
            @PathVariable Long id,
            @Valid @RequestBody ScheduleRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.scheduleTicket(id, body.scheduledAt(), currentUser));
    }

    @RequestMapping(value = {"/{id:[0-9]+}/assign", "/tickets/{id:[0-9]+}/assign"}, method = {RequestMethod.PATCH, RequestMethod.PUT})
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<TicketResponse> assign(
            @PathVariable Long id,
            @RequestParam(required = false) Long assigneeId,
            @Valid @RequestBody(required = false) AssignmentRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        Long resolvedAssignee = assigneeId != null ? assigneeId : (body != null ? body.assigneeId() : null);
        if (resolvedAssignee == null) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "assigneeId is required");
        return ResponseEntity.ok(ticketService.assign(id, resolvedAssignee, currentUser));
    }

    @PostMapping({"/{id:[0-9]+}/comments", "/tickets/{id:[0-9]+}/comments"})
    public ResponseEntity<TicketResponse> addComment(
            @PathVariable Long id,
            @RequestParam(required = false) String message,
            @Valid @RequestBody(required = false) CommentRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        String resolvedMsg = message != null ? message : (body != null ? body.message() : null);
        return ResponseEntity.ok(ticketService.addComment(id, resolvedMsg, currentUser));
    }

    @GetMapping("/sla-policies")
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<List<Map<String, Object>>> getSlaPolicies(
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.getSlaPolicies(communityId(currentUser, communityId)));
    }

    @GetMapping("/work-orders")
    @PreAuthorize("hasAuthority('Manage Tickets')")
    public ResponseEntity<Page<WorkOrderResponse>> getWorkOrders(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        Long ownCommunityId = communityId(currentUser, communityId);
        PageRequest bounded = boundedPage(page, size);
        return ResponseEntity.ok(workOrderService.listAllWorkOrders(ownCommunityId, status,
                bounded.getPageNumber(), bounded.getPageSize()));
    }

    @GetMapping("/dashboard/resident")
    public ResponseEntity<Map<String, Object>> residentDashboard(
            @RequestParam(required = false) Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        requireUser(currentUser);
        if (userId != null && !userId.equals(currentUser.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Dashboard is limited to the authenticated resident");
        }
        return ResponseEntity.ok(ticketService.getResidentDashboard(currentUser.getId(), boundedPage(page, size)));
    }

    private static Long communityId(AppUser user, Long requestedCommunityId) {
        requireUser(user);
        Long ownCommunityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (ownCommunityId == null || (requestedCommunityId != null && !requestedCommunityId.equals(ownCommunityId))) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community access denied");
        }
        return ownCommunityId;
    }

    private static void requireUser(AppUser user) {
        if (user == null) throw new org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required");
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be non-negative and size must be positive");
        return PageRequest.of(page, Math.min(size, 100));
    }
}
