package com.manacommunity.api.notification.orchestrator;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.*;
import com.manacommunity.api.notification.orchestrator.engine.NotificationRule;
import com.manacommunity.api.notification.orchestrator.event.DomainEvent;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/notifications/orchestrator")
@RequiredArgsConstructor
public class UnifiedNotificationController {

    private final UnifiedNotificationService notificationService;
    private final LoggedInUserService loggedInUserService;
    private final AppUserRepository userRepository;

    @Autowired(required = false)
    private NotificationProviderReadinessService providerReadinessService;

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN')")
    @PostMapping("/dispatch")
    public ResponseEntity<UnifiedNotificationResult> dispatch(
            @Valid @RequestBody UnifiedNotificationRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser sender = loggedInUserService.resolve(principal);
        if (!sender.hasRole("SUPER_ADMIN")) {
            requireMember(societyOf(sender), request.getRecipientUserId());
        }
        return ResponseEntity.ok(notificationService.orchestrate(request));
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN')")
    @PostMapping("/events")
    public ResponseEntity<List<UnifiedNotificationResult>> handleDomainEvent(
            @Valid @RequestBody DomainEvent event,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser sender = loggedInUserService.resolve(principal);
        if (!sender.hasRole("SUPER_ADMIN")) {
            // The society comes from the sender's account, never from the request.
            event.setCommunityId(societyOf(sender));
            requireMember(event.getCommunityId(), event.getDirectRecipientUserId());
            if (event.getTargetType() == null || "DIRECT_USER".equalsIgnoreCase(event.getTargetType())) {
                requireMember(event.getCommunityId(), numeric(event.getTargetId()));
            }
        }
        return ResponseEntity.ok(notificationService.handleDomainEvent(event));
    }

    private static Long societyOf(AppUser sender) {
        if (sender.getCommunity() == null) {
            throw new AccessDeniedException("Your account is not in a community");
        }
        return sender.getCommunity().getId();
    }

    private void requireMember(Long communityId, Long recipientId) {
        if (recipientId != null && !userRepository.findActiveMemberIds(communityId).contains(recipientId)) {
            throw new AccessDeniedException("The recipient is not an active member of your community");
        }
    }

    private static Long numeric(String id) {
        try {
            return id == null ? null : Long.valueOf(id.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN')")
    @PostMapping("/retry/{auditLogId}")
    public ResponseEntity<UnifiedNotificationResult> retryDelivery(@PathVariable Long auditLogId) {
        return ResponseEntity.ok(notificationService.retryDelivery(auditLogId));
    }

    @GetMapping("/rules")
    public ResponseEntity<List<NotificationRule>> getRules() {
        return ResponseEntity.ok(notificationService.getNotificationRules());
    }

    @GetMapping("/logs")
    public ResponseEntity<Page<NotificationAuditLog>> getMyAuditLogs(
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(notificationService.getAuditLogsForUser(user.getId(), pageable));
    }

    @GetMapping("/providers/readiness")
    @PreAuthorize("hasAnyRole('ADMIN','COMMUNITY_ADMIN','SECURITY_ADMIN','SUPER_ADMIN') or hasAuthority('VIEW_ADMIN')")
    public ResponseEntity<NotificationProviderReadinessService.ProviderReadinessReport> getProviderReadiness() {
        if (providerReadinessService == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(providerReadinessService.evaluate());
    }
}
