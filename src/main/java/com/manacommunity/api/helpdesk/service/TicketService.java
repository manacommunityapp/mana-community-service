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
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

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
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.DuesRestrictionService duesRestrictions;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.helpdesk.repository.HelpdeskCategoryRepository societyCategories;

    private static final Set<String> MANAGER_ROLES = Set.of("ADMIN", "SUPER_ADMIN", "COMMUNITY_ADMIN", "HELPDESK_ADMIN", "MANAGER");

    private static boolean hasManagerRole(AppUser user) {
        return user != null && user.getRole() != null && java.util.Arrays.stream(user.getRole().toUpperCase().split(","))
                .map(String::trim).anyMatch(MANAGER_ROLES::contains);
    }

    private static String generateClosureOtp() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }

    @Transactional(readOnly = true)
    public List<TicketResponse> getCommunityTickets(Long communityId, String statusFilter) {
        if (statusFilter != null && !"All".equalsIgnoreCase(statusFilter)) {
            Ticket.TicketStatus s = parseEnum(Ticket.TicketStatus.class, statusFilter);
            if (s != null) {
                return repo.findByCommunityAndStatuses(communityId, List.of(s))
                        .stream().map(ticket -> toResponse(ticket, false)).toList();
            }
        }
        return repo.findByCommunityIdOrderByCreatedAtDesc(communityId)
                .stream().map(ticket -> toResponse(ticket, false)).toList();
    }

    @Transactional(readOnly = true)
    public Page<TicketResponse> getCommunityTickets(Long communityId, String statusFilter, Pageable pageable) {
        if (statusFilter != null && !"All".equalsIgnoreCase(statusFilter)) {
            Ticket.TicketStatus status = parseEnum(Ticket.TicketStatus.class, statusFilter);
            if (status == null) throw new IllegalArgumentException("Invalid ticket status: " + statusFilter);
            return repo.findByCommunityAndStatuses(communityId, List.of(status), pageable).map(ticket -> toResponse(ticket, false));
        }
        return repo.findByCommunityIdOrderByCreatedAtDesc(communityId, pageable).map(ticket -> toResponse(ticket, false));
    }

    @Transactional(readOnly = true)
    public List<TicketResponse> getOpenTickets(Long communityId) {
        return repo.findByCommunityAndStatuses(communityId,
                        List.of(Ticket.TicketStatus.OPEN, Ticket.TicketStatus.IN_PROGRESS, Ticket.TicketStatus.ON_HOLD))
                .stream().map(ticket -> toResponse(ticket, false)).toList();
    }

    @Transactional(readOnly = true)
    public Page<TicketResponse> getOpenTickets(Long communityId, Pageable pageable) {
        return repo.findByCommunityAndStatuses(communityId,
                List.of(Ticket.TicketStatus.OPEN, Ticket.TicketStatus.IN_PROGRESS, Ticket.TicketStatus.ON_HOLD), pageable).map(ticket -> toResponse(ticket, false));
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
                List.of(Ticket.TicketStatus.OPEN, Ticket.TicketStatus.IN_PROGRESS, Ticket.TicketStatus.ON_HOLD)));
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

        boolean isManager = hasManagerRole(currentUser);
        if (!isManager && !ticket.getRaisedBy().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("You can only view your own tickets.");
        }

        return toResponse(ticket, ticket.getRaisedBy().getId().equals(currentUser.getId()));
    }

    @Transactional
    public TicketResponse create(TicketRequest req, AppUser user, Community community) {
        com.manacommunity.api.helpdesk.entity.HelpdeskCategory own = null;
        if (req.getCategoryId() != null) {
            if (societyCategories == null || community == null) {
                throw new IllegalArgumentException("Society categories are unavailable.");
            }
            own = societyCategories.findByIdAndCommunityId(req.getCategoryId(), community.getId())
                    .filter(com.manacommunity.api.helpdesk.entity.HelpdeskCategory::isActive)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown category."));
            req.setCategory(own.getBaseCategory().name());
            req.setSubCategory(own.getName());
        }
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

        // Safety hazards and urgent problems are always accepted, whatever the flat owes.
        boolean urgent = aiResult.isSafetyHazard() || priority == Ticket.TicketPriority.CRITICAL;
        if (!urgent && duesRestrictions != null && user != null && community != null && !hasManagerRole(user)) {
            duesRestrictions.requireNotBlocked(community.getId(), user.getId(),
                    com.manacommunity.api.finance.service.DuesRestrictionService.Restricted.HELPDESK);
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
                .preferredTimeSlot(req.getPreferredTimeSlot() != null ? HtmlSanitizer.sanitizePlainText(req.getPreferredTimeSlot()) : null)
                .locationArea(req.getLocationArea() != null ? HtmlSanitizer.sanitizePlainText(req.getLocationArea()) : null)
                .subCategory(req.getSubCategory() != null ? HtmlSanitizer.sanitizePlainText(req.getSubCategory()) : null)
                .department(own != null ? own.getDepartment() : null)
                .slaStatus(Ticket.SlaStatus.ON_TRACK)
                .urgencyScore(aiResult.urgencyScore())
                .aiClassificationJson(aiResult.toJson())
                .attachments(SlaEscalationService.sanitizeAttachmentUrls(req.getAttachments()))
                .escalationLevel(0)
                .escalated(false)
                .reopenCount(0)
                .residentSignoff(false)
                .closureOtp(generateClosureOtp())
                .build();

        Ticket saved = repo.save(ticket);
        notifyResident(saved.getRaisedBy().getId(),
                "Ticket raised: " + saved.getTicketNumber(),
                "Your complaint '" + saved.getSubject() + "' has been received. We'll keep you updated.",
                NotificationPriority.NORMAL);
        if (saved.getAssignedTo() != null) {
            notifyResident(saved.getAssignedTo().getId(), "New assigned ticket: " + saved.getTicketNumber(),
                    "A new helpdesk request has been assigned to you.", NotificationPriority.HIGH);
        }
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

        if (ticket.getStatus() != Ticket.TicketStatus.OPEN && ticket.getStatus() != Ticket.TicketStatus.IN_PROGRESS) {
            throw new IllegalStateException("Only open or in-progress tickets can be resolved.");
        }
        if (ticket.getAssignedTo() != null && !ticket.getAssignedTo().getId().equals(currentUser.getId())
                && !hasManagerRole(currentUser)) {
            throw new AccessDeniedException("Only the assigned technician or a helpdesk manager may resolve this ticket.");
        }
        String issuedCode = ticket.getClosureOtp();
        String submittedCode = req.resolutionCode();
        if (issuedCode == null || submittedCode == null
                || !MessageDigest.isEqual(issuedCode.getBytes(StandardCharsets.UTF_8), submittedCode.getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("The resident's handoff code is required to resolve this ticket.");
        }

        // Proof of work is mandatory before resolution.
        if (req.resolutionProofUrl() == null || req.resolutionProofUrl().isBlank()) {
            throw new IllegalArgumentException(
                    "Resolution proof (photo/document URL) is required before a ticket can be resolved.");
        }

        ticket.setStatus(Ticket.TicketStatus.RESOLVED);
        ticket.setClosureOtp(null);
        ticket.setResolvedAt(LocalDateTime.now());
        ticket.setResolutionNotes(HtmlSanitizer.sanitizeRichText(req.resolutionNotes()));
        ticket.setResolutionProofUrl(req.resolutionProofUrl());
        ticket.setResolutionCode(null);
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
        return toResponse(saved, false);
    }

    @Transactional
    public TicketResponse reopenTicket(Long id, TicketReopenRequest req, AppUser currentUser) {
        Ticket ticket = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", id));
        assertSameCommunity(ticket.getCommunity(), currentUser);
        boolean isManager = hasManagerRole(currentUser);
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
        ticket.setClosureOtp(generateClosureOtp());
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
        if (saved.getAssignedTo() != null) {
            notifyResident(saved.getAssignedTo().getId(), "Ticket reopened: " + saved.getTicketNumber(),
                    "The resident reopened this request. Please follow up.", NotificationPriority.HIGH);
        }
        return toResponse(saved, ticket.getRaisedBy().getId().equals(currentUser.getId()));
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
        changeHold(ticket, s, remarks);
        ticket.setStatus(s);
        if (remarks != null) ticket.setAdminRemarks(HtmlSanitizer.sanitizePlainText(remarks));
        Ticket saved = repo.save(ticket);
        notifyResident(saved.getRaisedBy().getId(), "Ticket update: " + saved.getTicketNumber(),
                "Your ticket is now " + saved.getStatus().name().replace('_', ' ').toLowerCase() + ".",
                NotificationPriority.NORMAL);
        return toResponse(saved, false);
    }

    /** Starts or ends a hold. Time on hold moves the SLA deadline and does not count towards escalation. */
    private static void changeHold(Ticket ticket, Ticket.TicketStatus next, String remarks) {
        boolean held = ticket.getStatus() == Ticket.TicketStatus.ON_HOLD;
        LocalDateTime now = LocalDateTime.now();
        if (next == Ticket.TicketStatus.ON_HOLD && !held) {
            if (ticket.getStatus() != Ticket.TicketStatus.OPEN && ticket.getStatus() != Ticket.TicketStatus.IN_PROGRESS) {
                throw new IllegalStateException("Only open tickets can be put on hold.");
            }
            if (remarks == null || remarks.isBlank()) {
                throw new IllegalArgumentException("Say why the ticket is going on hold.");
            }
            String reason = HtmlSanitizer.sanitizePlainText(remarks);
            ticket.setHoldReason(reason.length() > 500 ? reason.substring(0, 500) : reason);
            ticket.setHeldAt(now);
        } else if (held && next != Ticket.TicketStatus.ON_HOLD) {
            if (ticket.getHeldAt() != null) {
                long minutes = Math.max(0, java.time.Duration.between(ticket.getHeldAt(), now).toMinutes());
                ticket.setHeldMinutes((ticket.getHeldMinutes() == null ? 0 : ticket.getHeldMinutes()) + minutes);
                if (ticket.getSlaDueAt() != null) {
                    ticket.setSlaDueAt(ticket.getSlaDueAt().plusMinutes(minutes));
                }
            }
            ticket.setHeldAt(null);
            ticket.setHoldReason(null);
        }
    }

    @Transactional
    public TicketResponse submitResidentFeedback(Long ticketId, TicketFeedbackRequest feedback, AppUser currentUser) {
        Ticket ticket = repo.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", ticketId));
        assertSameCommunity(ticket.getCommunity(), currentUser);

        if (!ticket.getRaisedBy().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Only the resident who raised the ticket can submit sign-off feedback.");
        }
        if (ticket.getStatus() != Ticket.TicketStatus.RESOLVED) {
            throw new IllegalStateException("Resident sign-off is available only after the ticket has been resolved.");
        }

        ticket.setSatisfactionRating(feedback.getSatisfactionRating());
        ticket.setFeedbackRemarks(feedback.getFeedbackRemarks());
        ticket.setResidentSignoff(feedback.isSignOffConfirmed());
        ticket.setResidentSignoffAt(LocalDateTime.now());

        if (feedback.isSignOffConfirmed()) {
            ticket.setStatus(Ticket.TicketStatus.CLOSED);
            ticket.setClosureOtp(null);
            TicketComment signoffComment = TicketComment.builder()
                    .ticket(ticket)
                    .author(currentUser)
                    .message("🎉 Resident verified and signed off. Ticket closed. Rating: " + feedback.getSatisfactionRating() + "/5")
                    .build();
            commentRepository.save(signoffComment);
        } else {
            // Reopen ticket if resident is not satisfied
            ticket.setStatus(Ticket.TicketStatus.IN_PROGRESS);
            ticket.setClosureOtp(generateClosureOtp());
            ticket.setReopenCount(ticket.getReopenCount() + 1);
            ticket.setResolvedAt(null);
            TicketComment rejectionComment = TicketComment.builder()
                    .ticket(ticket)
                    .author(currentUser)
                    .message("⚠️ Resident rejected resolution (Reopen #" + ticket.getReopenCount() + "): " +
                            (feedback.getFeedbackRemarks() != null ? feedback.getFeedbackRemarks() : "Unsatisfactory resolution"))
                    .build();
            commentRepository.save(rejectionComment);
            if (ticket.getAssignedTo() != null) {
                notifyResident(ticket.getAssignedTo().getId(), "Resolution declined: " + ticket.getTicketNumber(),
                        "The resident did not accept the proposed resolution. Please follow up.",
                        NotificationPriority.HIGH);
            }
        }

        return toResponse(repo.save(ticket));
    }

    @Transactional
    public TicketResponse scheduleTicket(Long id, String scheduledAt, AppUser currentUser) {
        Ticket ticket = repo.findById(id).orElseThrow(() -> new ResourceNotFoundException("Ticket", id));
        assertSameCommunity(ticket.getCommunity(), currentUser);
        if (!hasManagerRole(currentUser)) throw new AccessDeniedException("Only helpdesk managers may confirm a visit time.");
        if (ticket.getStatus() != Ticket.TicketStatus.OPEN && ticket.getStatus() != Ticket.TicketStatus.IN_PROGRESS) {
            throw new IllegalStateException("Visit times can only be scheduled for open or in-progress tickets.");
        }
        final LocalDateTime visitAt;
        try { visitAt = LocalDateTime.parse(scheduledAt); }
        catch (RuntimeException ex) { throw new IllegalArgumentException("scheduledAt must be an ISO local date-time."); }
        if (!visitAt.isAfter(LocalDateTime.now())) throw new IllegalArgumentException("Visit time must be in the future.");
        if (ticket.getAssignedTo() == null) {
            throw new IllegalStateException("Assign a technician before confirming a visit time.");
        }
        ticket.setScheduledAt(visitAt);
        TicketComment comment = TicketComment.builder().ticket(ticket).author(currentUser)
                .message("Visit confirmed for " + visitAt.format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")) + ".").build();
        commentRepository.save(comment);
        Ticket saved = repo.save(ticket);
        notifyResident(saved.getRaisedBy().getId(), "Helpdesk visit scheduled: " + saved.getTicketNumber(),
                "A visit has been confirmed for " + visitAt.format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")) + ".", NotificationPriority.NORMAL);
        return toResponse(saved, false);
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
        Set<String> assignableRoles = Set.of("STAFF", "TECHNICIAN", "HELPDESK_ADMIN", "MANAGER", "COMMUNITY_ADMIN", "ADMIN", "SUPER_ADMIN");
        boolean isAssignable = assignee.getRole() != null && java.util.Arrays.stream(assignee.getRole().toUpperCase().split(","))
                .map(String::trim).anyMatch(assignableRoles::contains);
        if (!isAssignable) {
            throw new IllegalArgumentException("Assignee must be a community staff member or helpdesk manager.");
        }
        ticket.setAssignedTo(assignee);
        if (ticket.getStatus() == Ticket.TicketStatus.OPEN) {
            ticket.setStatus(Ticket.TicketStatus.IN_PROGRESS);
        }
        Ticket saved = repo.save(ticket);
        notifyResident(saved.getRaisedBy().getId(), "Ticket assigned: " + saved.getTicketNumber(),
                "Your request is assigned to " + assignee.getFullName() + ".",
                NotificationPriority.NORMAL);
        return toResponse(saved, false);
    }

    @Transactional
    public TicketResponse addComment(Long ticketId, String message, AppUser author) {
        Ticket ticket = repo.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", ticketId));
        assertSameCommunity(ticket.getCommunity(), author);
        boolean isManager = hasManagerRole(author);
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
        return toResponse(repo.save(ticket), ticket.getRaisedBy().getId().equals(author.getId()));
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

        return toResponse(ticket, false);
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
        return toResponse(t, true);
    }

    private TicketResponse toResponse(Ticket t, boolean includeClosureOtp) {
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
                .assignedToPhone(includeClosureOtp && t.getAssignedTo() != null ? t.getAssignedTo().getPhone() : null)
                .communityId(t.getCommunity() != null ? t.getCommunity().getId() : null)
                .slaDueAt(formatDt(t.getSlaDueAt()))
                .preferredTimeSlot(t.getPreferredTimeSlot())
                .scheduledAt(formatDt(t.getScheduledAt()))
                .locationArea(t.getLocationArea())
                .subCategory(t.getSubCategory())
                .closureOtp(includeClosureOtp && (t.getStatus() == Ticket.TicketStatus.OPEN || t.getStatus() == Ticket.TicketStatus.IN_PROGRESS) ? t.getClosureOtp() : null)
                .slaStatus(t.getSlaStatus() != null ? t.getSlaStatus().name() : null)
                .urgencyScore(t.getUrgencyScore())
                .aiClassificationJson(t.getAiClassificationJson())
                .resolutionNotes(t.getResolutionNotes())
                .resolutionProofUrl(t.getResolutionProofUrl())
                .reopenCount(t.getReopenCount())
                .reopened(t.getReopenCount() > 0 && t.getStatus() != Ticket.TicketStatus.RESOLVED
                        && t.getStatus() != Ticket.TicketStatus.CLOSED && t.getStatus() != Ticket.TicketStatus.REJECTED)
                .department(t.getDepartment())
                .holdReason(t.getHoldReason())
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
            return toResponse(ticket, false);
        }

        ticket.setStatus(Ticket.TicketStatus.CLOSED);
        TicketComment comment = TicketComment.builder()
                .ticket(ticket)
                .author(currentUser)
                .message("Ticket closed after resident sign-off.")
                .build();
        commentRepository.save(comment);

        return toResponse(repo.save(ticket), false);
    }
}
