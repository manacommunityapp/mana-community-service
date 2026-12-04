package com.manacommunity.api.helpdesk.controller;

import com.manacommunity.api.helpdesk.dto.HelpdeskAnalyticsResponse;
import com.manacommunity.api.helpdesk.dto.TicketFeedbackRequest;
import com.manacommunity.api.helpdesk.dto.TicketRequest;
import com.manacommunity.api.helpdesk.dto.TicketResponse;
import com.manacommunity.api.helpdesk.entity.TicketSlaRule;
import com.manacommunity.api.helpdesk.repository.TicketSlaRuleRepository;
import com.manacommunity.api.helpdesk.service.TicketService;
import com.manacommunity.api.user.model.AppUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/v1/helpdesk/tickets")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Tag(name = "Helpdesk & SLA", description = "Enterprise community helpdesk, SLA tracking, and ticket management APIs")
public class TicketController {

    private final TicketService ticketService;
    private final TicketSlaRuleRepository slaRuleRepository;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    @Operation(summary = "Get all tickets in the community with optional status filter")
    public ResponseEntity<List<TicketResponse>> getCommunityTickets(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        Long communityId = currentUser.getCommunity() != null ? currentUser.getCommunity().getId() : principal.getCommunityId();
        return ResponseEntity.ok(ticketService.getCommunityTickets(communityId, status));
    }

    @GetMapping("/open")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    @Operation(summary = "Get active open/in-progress tickets")
    public ResponseEntity<List<TicketResponse>> getOpenTickets(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        Long communityId = currentUser.getCommunity() != null ? currentUser.getCommunity().getId() : principal.getCommunityId();
        return ResponseEntity.ok(ticketService.getOpenTickets(communityId));
    }

    @GetMapping("/my")
    @Operation(summary = "Get tickets raised by current user")
    public ResponseEntity<List<TicketResponse>> getMyTickets(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.getMyTickets(currentUser.getId()));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get ticket details by ID")
    public ResponseEntity<TicketResponse> getById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.getById(id, currentUser));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('Create Ticket')")
    @Operation(summary = "Raise a new helpdesk ticket with SLA calculation")
    public ResponseEntity<TicketResponse> create(
            @Valid @RequestBody TicketRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return new ResponseEntity<>(ticketService.create(req, currentUser, currentUser.getCommunity()), HttpStatus.CREATED);
    }

    @PostMapping("/ai-classify")
    @Operation(summary = "AI real-time triage analysis and category/priority suggestion")
    public ResponseEntity<com.manacommunity.api.helpdesk.dto.HelpdeskAiDtos.AiClassificationResult> classifyAi(
            @Valid @RequestBody com.manacommunity.api.helpdesk.dto.HelpdeskAiDtos.AiClassificationRequest req) {
        return ResponseEntity.ok(ticketService.classifyAi(req));
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    @Operation(summary = "Resolve ticket with resolution notes, proof URL, and completion code")
    public ResponseEntity<TicketResponse> resolveTicket(
            @PathVariable Long id,
            @Valid @RequestBody com.manacommunity.api.helpdesk.dto.HelpdeskAiDtos.TicketResolutionRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.resolveTicket(id, req, currentUser));
    }

    @PostMapping("/{id}/reopen")
    @Operation(summary = "Reopen ticket with rejection reason and incremented reopen counter")
    public ResponseEntity<TicketResponse> reopenTicket(
            @PathVariable Long id,
            @Valid @RequestBody com.manacommunity.api.helpdesk.dto.HelpdeskAiDtos.TicketReopenRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.reopenTicket(id, req, currentUser));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    @Operation(summary = "Update ticket status (Admin/Staff)")
    public ResponseEntity<TicketResponse> updateStatus(
            @PathVariable Long id,
            @RequestParam String status,
            @RequestParam(required = false) String remarks,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.updateStatus(id, status, remarks, currentUser));
    }

    @PostMapping("/{id}/feedback")
    @Operation(summary = "Submit resident sign-off confirmation and CSAT satisfaction rating")
    public ResponseEntity<TicketResponse> submitFeedback(
            @PathVariable Long id,
            @Valid @RequestBody TicketFeedbackRequest feedback,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.submitResidentFeedback(id, feedback, currentUser));
    }

    @PatchMapping("/{id}/assign")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    @Operation(summary = "Assign ticket to technician or manager")
    public ResponseEntity<TicketResponse> assign(
            @PathVariable Long id,
            @RequestParam Long assigneeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.assign(id, assigneeId, currentUser));
    }

    @PostMapping("/{id}/comments")
    @Operation(summary = "Add comment to a ticket thread")
    public ResponseEntity<TicketResponse> addComment(
            @PathVariable Long id,
            @RequestParam String message,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.addComment(id, message, currentUser));
    }

    @PostMapping("/{id}/escalate-check")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    @Operation(summary = "Trigger SLA check and auto-escalate if breached")
    public ResponseEntity<TicketResponse> checkAndEscalate(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ticketService.checkAndEscalate(id));
    }

    @GetMapping("/analytics")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    @Operation(summary = "Get helpdesk SLA and performance analytics for a community")
    public ResponseEntity<HelpdeskAnalyticsResponse> getAnalytics(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        Long communityId = currentUser.getCommunity() != null ? currentUser.getCommunity().getId() : principal.getCommunityId();
        return ResponseEntity.ok(ticketService.getAnalytics(communityId));
    }

    @GetMapping("/sla-policies")
    @Operation(summary = "List active SLA policies for the community")
    public ResponseEntity<List<TicketSlaRule>> getSlaPolicies(
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long ownCommunityId = caller.getCommunity() != null ? caller.getCommunity().getId() : principal.getCommunityId();
        if (communityId != null && !caller.hasRole("SUPER_ADMIN") && !communityId.equals(ownCommunityId)) {
            throw new AccessDeniedException("Cross-community SLA policy access denied");
        }
        Long targetCommunity = communityId != null ? communityId : ownCommunityId;
        List<TicketSlaRule> rules = slaRuleRepository.findAll().stream()
                .filter(r -> r.isActive() && (r.getCommunity() == null || r.getCommunity().getId().equals(targetCommunity)))
                .toList();
        return ResponseEntity.ok(rules);
    }
}
