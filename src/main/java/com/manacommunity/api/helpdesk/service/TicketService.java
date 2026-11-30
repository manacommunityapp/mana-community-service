package com.manacommunity.api.helpdesk.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.helpdesk.dto.HelpdeskAiDtos.*;
import com.manacommunity.api.helpdesk.dto.HelpdeskAnalyticsResponse;
import com.manacommunity.api.helpdesk.dto.TicketFeedbackRequest;
import com.manacommunity.api.helpdesk.dto.TicketRequest;
import com.manacommunity.api.helpdesk.dto.TicketResponse;
import com.manacommunity.api.helpdesk.engine.HelpdeskAiClassificationEngine;
import com.manacommunity.api.helpdesk.engine.HelpdeskAssignmentEngine;
import com.manacommunity.api.helpdesk.engine.HelpdeskSlaEngine;
import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.helpdesk.entity.TicketComment;
import com.manacommunity.api.helpdesk.entity.TicketSlaRule;
import com.manacommunity.api.helpdesk.repository.TicketCommentRepository;
import com.manacommunity.api.helpdesk.repository.TicketRepository;
import com.manacommunity.api.helpdesk.repository.TicketSlaRuleRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.util.HtmlSanitizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
@Slf4j
public class TicketService {

    private final TicketRepository repo;
    private final TicketCommentRepository commentRepository;
    private final TicketSlaRuleRepository slaRuleRepository;
    private final AppUserRepository userRepo;
    private final HelpdeskSlaEngine slaEngine;
    private final HelpdeskAiClassificationEngine aiClassificationEngine;
    private final HelpdeskAssignmentEngine assignmentEngine;
    private final UnifiedNotificationService notificationService;

    @Transactional(readOnly = true)
    public List<TicketResponse> getCommunityTickets(Long communityId, String statusFilter) {
        if (statusFilter != null && !"All".equalsIgnoreCase(statusFilter)) {
            Ticket.TicketStatus s = parseEnum(Ticket.TicketStatus.class, statusFilter);
            if (s != null) {
                return repo.findByCommunityAndStatuses(communityId, List.of(s))
                        .stream().map(this::toResponse).toList();
            }
        }
        return repo.findByCommunityIdOrderByCreatedAtDesc(communityId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<TicketResponse> getCommunityTickets(Long communityId, String statusFilter, Pageable pageable) {
        if (statusFilter != null && !"All".equalsIgnoreCase(statusFilter)) {
            Ticket.TicketStatus status = parseEnum(Ticket.TicketStatus.class, statusFilter);
            if (status == null) throw new IllegalArgumentException("Invalid ticket status: " + statusFilter);
            return repo.findByCommunityAndStatuses(communityId, List.of(status), pageable).map(this::toResponse);
        }
        return repo.findByCommunityIdOrderByCreatedAtDesc(communityId, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public List<TicketResponse> getOpenTickets(Long communityId) {
        return repo.findByCommunityAndStatuses(communityId,
                        List.of(Ticket.TicketStatus.OPEN, Ticket.TicketStatus.IN_PROGRESS))
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<TicketResponse> getOpenTickets(Long communityId, Pageable pageable) {
        return repo.findByCommunityAndStatuses(communityId,
                List.of(Ticket.TicketStatus.OPEN, Ticket.TicketStatus.IN_PROGRESS), pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public List<TicketResponse> getMyTickets(Long userId) {
        return repo.findByRaisedByIdOrderByCreatedAtDesc(userId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<TicketResponse> getMyTickets(Long userId, Pageable pageable) {
        return repo.findByRaisedByIdOrderByCreatedAtDesc(userId, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getResidentDashboard(Long userId, Pageable pageable) {
        LocalDateTime monthStart = LocalDateTime.now().withDayOfMonth(1).toLocalDate().atStartOfDay();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("openTickets", repo.countByRaisedByIdAndStatusIn(userId,
                List.of(Ticket.TicketStatus.OPEN, Ticket.TicketStatus.IN_PROGRESS)));
        result.put("resolvedThisMonth", repo.countRecentlyResolvedByResident(userId,
                List.of(Ticket.TicketStatus.RESOLVED, Ticket.TicketStatus.CLOSED), monthStart));
        result.put("avgResolutionDays", null);
        result.put("pendingWorkOrders", null);
        result.put("recentTickets", getMyTickets(userId, pageable).getContent());
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getSlaPolicies(Long communityId) {
        List<TicketSlaRule> rules = new java.util.ArrayList<>(
                slaRuleRepository.findByCommunityIsNullAndActiveTrueOrderByCategoryAscPriorityAsc());
        rules.addAll(slaRuleRepository.findByCommunityIdAndActiveTrueOrderByCategoryAscPriorityAsc(communityId));
        return rules.stream().map(rule -> {
            Map<String, Object> policy = new LinkedHashMap<>();
            policy.put("id", rule.getId());
            policy.put("communityId", rule.getCommunity() != null ? rule.getCommunity().getId() : null);
            policy.put("category", rule.getCategory().name());
            policy.put("priority", rule.getPriority().name());
            policy.put("resolutionTimeHours", rule.getResolutionTimeHours());
            policy.put("escalationLevel1Hours", rule.getEscalationLevel1Hours());
            policy.put("escalationLevel2Hours", rule.getEscalationLevel2Hours());
            return policy;
        }).toList();
    }

    @Transactional(readOnly = true)
    public TicketResponse getById(Long id, AppUser currentUser) {
        Ticket ticket = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", id));

        assertSameCommunity(ticket.getCommunity(), currentUser);

        String role = currentUser.getRole() != null ? currentUser.getRole().toUpperCase() : "";
        boolean isManager = Set.of("ADMIN", "SUPER_ADMIN", "COMMUNITY_ADMIN", "HELPDESK_ADMIN").contains(role);
        if (!isManager && !ticket.getRaisedBy().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("You can only view your own tickets.");
        }

        return toResponse(ticket);
    }

    @Transactional
    public TicketResponse create(TicketRequest req, AppUser user, Community community) {
        // AI Triage and Safety Classification
        AiClassificationResult aiResult = aiClassificationEngine.classifyTicket(req.getSubject(), req.getDescription());

        Ticket.TicketCategory category;
        if (req.getCategory() != null && !req.getCategory().isBlank()) {
            category = parseEnum(Ticket.TicketCategory.class, req.getCategory().toUpperCase());
            if (category == null) throw new IllegalArgumentException("Invalid ticket category: " + req.getCategory());
        } else {
            category = aiResult.category();
        }

        // If safety hazard detected, auto-override priority to CRITICAL
        Ticket.TicketPriority priority;
        if (aiResult.isSafetyHazard()) {
            priority = Ticket.TicketPriority.CRITICAL;
        } else if (req.getPriority() != null && !req.getPriority().isBlank()) {
            priority = parseEnum(Ticket.TicketPriority.class, req.getPriority().toUpperCase());
            if (priority == null) throw new IllegalArgumentException("Invalid ticket priority: " + req.getPriority());
        } else {
            priority = aiResult.suggestedPriority();
        }

        TicketSlaRule rule = slaRuleRepository.findByCategoryAndPriorityAndCommunityIdAndActiveTrue(
                category, priority, community != null ? community.getId() : null)
                .or(() -> slaRuleRepository.findByCategoryAndPriorityAndCommunityIsNullAndActiveTrue(category, priority))
                .orElse(null);

        LocalDateTime createdAt = LocalDateTime.now();
        LocalDateTime slaDueAt = slaEngine.calculateSlaDueDate(createdAt, priority, rule);

        // Automated Technician Assignment if applicable
        AppUser assignee = null;
        Ticket.TicketStatus initialStatus = Ticket.TicketStatus.OPEN;
        if (community != null) {
            assignee = assignmentEngine.recommendAssignee(category, community.getId()).orElse(null);
            if (assignee != null) {
                initialStatus = Ticket.TicketStatus.IN_PROGRESS;
            }
        }

        Ticket ticket = Ticket.builder()
                .ticketNumber(generateTicketNumber())
                .subject(HtmlSanitizer.sanitizePlainText(req.getSubject()))
                .description(HtmlSanitizer.sanitizeRichText(req.getDescription()))
                .category(category)
                .priority(priority)
                .status(initialStatus)
                .raisedBy(user)
                .assignedTo(assignee)
                .community(community)
                .slaDueAt(slaDueAt)
                .slaStatus(Ticket.SlaStatus.ON_TRACK)
                .urgencyScore(aiResult.urgencyScore())
                .aiClassificationJson(aiResult.toJson())
                .attachments(SlaEscalationService.sanitizeAttachmentUrls(req.getAttachments()))
                .escalationLevel(0)
                .escalated(false)
                .reopenCount(0)
                .residentSignoff(false)
                .build();

        Ticket saved = repo.save(ticket);
        notifyResident(saved.getRaisedBy().getId(),
                "Ticket raised: " + saved.getTicketNumber(),
                "Your complaint '" + saved.getSubject() + "' has been received. We'll keep you updated.",
                NotificationPriority.NORMAL);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public AiClassificationResult classifyAi(AiClassificationRequest req) {
        return aiClassificationEngine.classifyTicket(req.subject(), req.description());
    }

    @Transactional
    public TicketResponse resolveTicket(Long id, TicketResolutionRequest req, AppUser currentUser) {
        Ticket ticket = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", id));
        assertSameCommunity(ticket.getCommunity(), currentUser);

        // #10: proof of work is mandatory before resolution
        if (req.resolutionProofUrl() == null || req.resolutionProofUrl().isBlank()) {
            throw new IllegalArgumentException(
                    "Resolution proof (photo/document URL) is required before a ticket can be resolved.");
        }

        ticket.setStatus(Ticket.TicketStatus.RESOLVED);
        ticket.setResolvedAt(LocalDateTime.now());
        ticket.setResolutionNotes(HtmlSanitizer.sanitizeRichText(req.resolutionNotes()));
        ticket.setResolutionProofUrl(req.resolutionProofUrl());
        ticket.setResolutionCode(req.resolutionCode());
        if (req.remarks() != null && !req.remarks().isBlank()) {
            ticket.setAdminRemarks(HtmlSanitizer.sanitizePlainText(req.remarks()));
        }

        // Add audit comment
        TicketComment resolutionComment = TicketComment.builder()
                .ticket(ticket)
                .author(currentUser)
                .message("✅ Ticket resolved: " + (req.resolutionNotes() != null ? req.resolutionNotes() : "Work completed"))
                .build();
        commentRepository.save(resolutionComment);

        Ticket saved = repo.save(ticket);
        notifyResident(saved.getRaisedBy().getId(),
                "Ticket resolved: " + saved.getTicketNumber(),
                "Your complaint '" + saved.getSubject() + "' has been resolved. Please sign off if you are satisfied.",
                NotificationPriority.HIGH);
        return toResponse(saved);
    }

    @Transactional
    public TicketResponse reopenTicket(Long id, TicketReopenRequest req, AppUser currentUser) {
        Ticket ticket = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", id));
        assertSameCommunity(ticket.getCommunity(), currentUser);
        String role = currentUser.getRole() != null ? currentUser.getRole().toUpperCase() : "";
        boolean isManager = Set.of("ADMIN", "SUPER_ADMIN", "COMMUNITY_ADMIN", "HELPDESK_ADMIN").contains(role);
        if (!isManager && !ticket.getRaisedBy().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Only the ticket owner or a helpdesk manager may reopen it.");
        }
        if (ticket.getStatus() != Ticket.TicketStatus.RESOLVED && ticket.getStatus() != Ticket.TicketStatus.CLOSED) {
            throw new IllegalStateException("Only resolved or closed tickets may be reopened.");
        }
        if (req.reason() == null || req.reason().isBlank() || req.reason().length() > 2000) {
            throw new IllegalArgumentException("A reopen reason of up to 2000 characters is required.");
        }

        ticket.setStatus(Ticket.TicketStatus.IN_PROGRESS);
        ticket.setReopenCount(ticket.getReopenCount() + 1);
        ticket.setResidentSignoff(false);

        // Reset resolvedAt
        ticket.setResolvedAt(null);

        TicketComment comment = TicketComment.builder()
                .ticket(ticket)
                .author(currentUser)
                .message("🔄 Ticket reopened (Reopen #" + ticket.getReopenCount() + "): " + req.reason())
                .build();
        commentRepository.save(comment);

        Ticket saved = repo.save(ticket);
        notifyResident(saved.getRaisedBy().getId(),
                "Ticket re-opened: " + saved.getTicketNumber(),
                "Your complaint '" + saved.getSubject() + "' has been re-opened and is being worked on.",
                NotificationPriority.NORMAL);
        return toResponse(saved);
    }

    @Transactional
    public TicketResponse updateStatus(Long id, String status, String remarks, AppUser currentUser) {
        Ticket ticket = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", id));
        assertSameCommunity(ticket.getCommunity(), currentUser);
        Ticket.TicketStatus s = parseEnum(Ticket.TicketStatus.class, status);
        if (s == null) throw new IllegalArgumentException("Invalid ticket status: " + status);
        if (s == Ticket.TicketStatus.RESOLVED || s == Ticket.TicketStatus.CLOSED) {
            throw new IllegalStateException("Tickets must use the resolution proof and resident sign-off workflows to resolve or close.");
        }
        if (ticket.getStatus() == Ticket.TicketStatus.CLOSED) {
            throw new IllegalStateException("A closed ticket cannot be reopened through status update.");
        }
        ticket.setStatus(s);
        if (remarks != null) ticket.setAdminRemarks(HtmlSanitizer.sanitizePlainText(remarks));
        return toResponse(repo.save(ticket));
    }

    @Transactional
    public TicketResponse submitResidentFeedback(Long ticketId, TicketFeedbackRequest feedback, AppUser currentUser) {
        Ticket ticket = repo.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", ticketId));
        assertSameCommunity(ticket.getCommunity(), currentUser);

        if (!ticket.getRaisedBy().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Only the resident who raised the ticket can submit sign-off feedback.");
        }

        ticket.setSatisfactionRating(feedback.getSatisfactionRating());
        ticket.setFeedbackRemarks(feedback.getFeedbackRemarks());
        ticket.setResidentSignoff(feedback.isSignOffConfirmed());
        ticket.setResidentSignoffAt(LocalDateTime.now());

        if (feedback.isSignOffConfirmed()) {
            ticket.setStatus(Ticket.TicketStatus.CLOSED);
            TicketComment signoffComment = TicketComment.builder()
                    .ticket(ticket)
                    .author(currentUser)
                    .message("🎉 Resident verified and signed off. Ticket closed. Rating: " + feedback.getSatisfactionRating() + "/5")
                    .build();
            commentRepository.save(signoffComment);
        } else {
            // Reopen ticket if resident is not satisfied
            ticket.setStatus(Ticket.TicketStatus.IN_PROGRESS);
            ticket.setReopenCount(ticket.getReopenCount() + 1);
            ticket.setResolvedAt(null);
            TicketComment rejectionComment = TicketComment.builder()
                    .ticket(ticket)
                    .author(currentUser)
                    .message("⚠️ Resident rejected resolution (Reopen #" + ticket.getReopenCount() + "): " +
                            (feedback.getFeedbackRemarks() != null ? feedback.getFeedbackRemarks() : "Unsatisfactory resolution"))
                    .build();
            commentRepository.save(rejectionComment);
        }

        return toResponse(repo.save(ticket));
    }

    @Transactional
    public TicketResponse assign(Long id, Long assigneeId, AppUser currentUser) {
        Ticket ticket = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", id));
        assertSameCommunity(ticket.getCommunity(), currentUser);
        AppUser assignee = userRepo.findById(assigneeId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", assigneeId));
        if (assignee.getCommunity() == null || ticket.getCommunity() == null
                || !assignee.getCommunity().getId().equals(ticket.getCommunity().getId())) {
            throw new IllegalArgumentException("Assignee must belong to the ticket's community.");
        }
        ticket.setAssignedTo(assignee);
        if (ticket.getStatus() == Ticket.TicketStatus.OPEN) {
            ticket.setStatus(Ticket.TicketStatus.IN_PROGRESS);
        }
        return toResponse(repo.save(ticket));
    }

    @Transactional
    public TicketResponse addComment(Long ticketId, String message, AppUser author) {
        Ticket ticket = repo.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", ticketId));
        assertSameCommunity(ticket.getCommunity(), author);
        String authorRole = author.getRole() != null ? author.getRole().toUpperCase() : "";
        boolean isManager = Set.of("ADMIN", "SUPER_ADMIN", "COMMUNITY_ADMIN", "HELPDESK_ADMIN").contains(authorRole);
        if (!isManager && !ticket.getRaisedBy().getId().equals(author.getId())) {
            throw new AccessDeniedException("Only the ticket owner or a helpdesk manager may add comments.");
        }
        if (message == null || message.isBlank() || message.length() > 5000) {
            throw new IllegalArgumentException("Comment must contain 1 to 5000 characters.");
        }
        TicketComment comment = TicketComment.builder()
                .message(HtmlSanitizer.sanitizeRichText(message))
                .ticket(ticket)
                .author(author)
                .build();
        ticket.getComments().add(comment);
        return toResponse(repo.save(ticket));
    }

    @Transactional
    public TicketResponse checkAndEscalate(Long ticketId) {
        Ticket ticket = repo.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", ticketId));

        final Ticket.TicketCategory category = ticket.getCategory();
        final Ticket.TicketPriority priority = ticket.getPriority();
        final Long communityId = ticket.getCommunity() != null ? ticket.getCommunity().getId() : null;

        TicketSlaRule rule = slaRuleRepository.findByCategoryAndPriorityAndCommunityIdAndActiveTrue(
                category, priority, communityId)
                .or(() -> slaRuleRepository.findByCategoryAndPriorityAndCommunityIsNullAndActiveTrue(category, priority))
                .orElse(null);

        int targetLevel = slaEngine.evaluateEscalationLevel(ticket, LocalDateTime.now(), rule);
        if (targetLevel > ticket.getEscalationLevel()) {
            ticket.setEscalated(true);
            ticket.setEscalationLevel(targetLevel);
            ticket.setEscalatedAt(LocalDateTime.now());
            ticket.setLastEscalatedAt(LocalDateTime.now());
            ticket = repo.save(ticket);
        }

        return toResponse(ticket);
    }

    @Transactional(readOnly = true)
    public HelpdeskAnalyticsResponse getAnalytics(Long communityId) {
        List<Ticket> tickets = repo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return slaEngine.calculateAnalytics(tickets);
    }

    private String generateTicketNumber() {
        return "TKT-" + ThreadLocalRandom.current().nextInt(100000, 999999);
    }

    private void assertSameCommunity(Community ticketCommunity, AppUser user) {
        Long userCommunityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        Long ticketCommunityId = ticketCommunity != null ? ticketCommunity.getId() : null;
        if (ticketCommunityId == null || !ticketCommunityId.equals(userCommunityId)) {
            throw new AccessDeniedException("Access denied: resource belongs to a different community.");
        }
    }

    private TicketResponse toResponse(Ticket t) {
        return TicketResponse.builder()
                .id(t.getId())
                .ticketNumber(t.getTicketNumber())
                .subject(t.getSubject())
                .description(t.getDescription())
                .category(t.getCategory().name())
                .priority(t.getPriority().name())
                .status(t.getStatus().name())
                .adminRemarks(t.getAdminRemarks())
                .raisedById(t.getRaisedBy().getId())
                .raisedByName(t.getRaisedBy().getFullName())
                .assignedToId(t.getAssignedTo() != null ? t.getAssignedTo().getId() : null)
                .assignedToName(t.getAssignedTo() != null ? t.getAssignedTo().getFullName() : null)
                .communityId(t.getCommunity() != null ? t.getCommunity().getId() : null)
                .slaDueAt(formatDt(t.getSlaDueAt()))
                .slaStatus(t.getSlaStatus() != null ? t.getSlaStatus().name() : null)
                .urgencyScore(t.getUrgencyScore())
                .aiClassificationJson(t.getAiClassificationJson())
                .resolutionNotes(t.getResolutionNotes())
                .resolutionProofUrl(t.getResolutionProofUrl())
                .resolutionCode(t.getResolutionCode())
                .reopenCount(t.getReopenCount())
                .isEscalated(t.isEscalated())
                .escalatedAt(formatDt(t.getEscalatedAt()))
                .escalationLevel(t.getEscalationLevel())
                .satisfactionRating(t.getSatisfactionRating())
                .feedbackRemarks(t.getFeedbackRemarks())
                .residentSignoff(t.isResidentSignoff())
                .residentSignoffAt(formatDt(t.getResidentSignoffAt()))
                .attachments(t.getAttachments())
                .resolvedAt(formatDt(t.getResolvedAt()))
                .createdAt(formatDt(t.getCreatedAt()))
                .updatedAt(formatDt(t.getUpdatedAt()))
                .comments(t.getComments() != null
                        ? t.getComments().stream().map(c -> TicketResponse.CommentDto.builder()
                                .id(c.getId())
                                .message(c.getMessage())
                                .authorId(c.getAuthor() != null ? c.getAuthor().getId() : null)
                                .authorName(c.getAuthor() != null ? c.getAuthor().getFullName() : "System")
                                .createdAt(formatDt(c.getCreatedAt()))
                                .build()).toList()
                        : List.of())
                .build();
    }

    private String formatDt(LocalDateTime dt) {
        return dt != null ? dt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null;
    }

    private <E extends Enum<E>> E parseEnum(Class<E> enumClass, String value) {
        if (value == null || value.isBlank()) return null;
        try { return Enum.valueOf(enumClass, value); }
        catch (IllegalArgumentException e) { return null; }
    }

    private <E extends Enum<E>> E parseEnumOrDefault(Class<E> enumClass, String value, E def) {
        E r = parseEnum(enumClass, value);
        return r != null ? r : def;
    }

    // ---- #8: resident notification helper ---- //

    private void notifyResident(Long residentUserId, String title, String body,
                                 NotificationPriority priority) {
        try {
            notificationService.orchestrate(
                    UnifiedNotificationRequest.builder()
                            .recipientUserId(residentUserId)
                            .category(NotificationCategory.HELPDESK_TICKET)
                            .priority(priority)
                            .title(title)
                            .body(body)
                            .build());
        } catch (Exception ex) {
            log.warn("Failed to send helpdesk notification to user {}: {}", residentUserId, ex.getMessage());
        }
    }

    // ---- #10: explicit close gate ---- //

    /**
     * Closes a ticket only after the resident has signed off via
     * {@link #submitResidentFeedback}. Direct CLOSED transition is blocked here
     * so staff cannot short-circuit resident sign-off.
     */
    @Transactional
    public TicketResponse closeTicket(Long id, AppUser currentUser) {
        Ticket ticket = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", id));
        assertSameCommunity(ticket.getCommunity(), currentUser);

        if (!ticket.isResidentSignoff()) {
            throw new IllegalStateException(
                    "Ticket " + ticket.getTicketNumber()
                    + " cannot be closed: resident sign-off is required first.");
        }
        if (ticket.getStatus() == Ticket.TicketStatus.CLOSED) {
            return toResponse(ticket);
        }

        ticket.setStatus(Ticket.TicketStatus.CLOSED);
        TicketComment comment = TicketComment.builder()
                .ticket(ticket)
                .author(currentUser)
                .message("Ticket closed after resident sign-off.")
                .build();
        commentRepository.save(comment);

        return toResponse(repo.save(ticket));
    }
}
