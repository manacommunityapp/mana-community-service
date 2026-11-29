package com.manacommunity.api.forum;

import com.manacommunity.api.chat.engine.ChatModerationEngine;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.helpdesk.entity.HelpdeskTicket;
import com.manacommunity.api.helpdesk.service.SlaEscalationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ContentModerationService {

    public static final int AUTO_ESCALATION_THRESHOLD = 3;

    private static final Pattern PHISHING_OR_FRAUD_AD_PATTERN = Pattern.compile(
            "(https?://(bit\\.ly|tinyurl\\.com|t\\.co|shorturl\\.at)|send\\s+advance\\s+to|upi\\s+advance|guaranteed\\s+returns|free\\s+crypto)",
            Pattern.CASE_INSENSITIVE);

    private final ContentReportRepository reportRepository;
    private final ForumPostRepository postRepository;

    @Autowired(required = false)
    private ChatModerationEngine chatModerationEngine;

    @Autowired(required = false)
    private SlaEscalationService slaEscalationService;

    public void validateContentCleanAndNotSpam(String title, String body, List<String> recentTextsFromSameAuthor) {
        String combined = ((title != null ? title : "") + " " + (body != null ? body : "")).trim();
        if (combined.isEmpty()) {
            return;
        }
        if (PHISHING_OR_FRAUD_AD_PATTERN.matcher(combined).find()) {
            throw new IllegalArgumentException("Content blocked by anti-fraud filter: suspicious link or payment solicitation");
        }
        if (chatModerationEngine != null && chatModerationEngine.containsInappropriateContent(combined)) {
            throw new IllegalArgumentException("Content blocked: contains prohibited keywords");
        }
        if (recentTextsFromSameAuthor != null) {
            String normalized = combined.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            boolean duplicateSpam = recentTextsFromSameAuthor.stream()
                    .filter(Objects::nonNull)
                    .map(t -> t.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " "))
                    .anyMatch(t -> t.equals(normalized));
            if (duplicateSpam) {
                throw new IllegalStateException("Duplicate spam post throttled; please wait before reposting similar content");
            }
        }
    }

    @Transactional
    public ContentReport reportContent(Long communityId, Long reporterId, String targetType,
                                       Long targetId, String reason, String details) {
        String type = targetType != null ? targetType.toUpperCase(Locale.ROOT) : "FORUM_POST";
        String cleanReason = reason != null && !reason.isBlank() ? reason.toUpperCase(Locale.ROOT) : "SPAM";

        if (reportRepository.existsByTargetTypeAndTargetIdAndReporterId(type, targetId, reporterId)) {
            throw new IllegalStateException("You have already reported this content");
        }

        ContentReport report = reportRepository.save(ContentReport.builder()
                .communityId(communityId)
                .targetType(type)
                .targetId(targetId)
                .reporterId(reporterId)
                .reason(cleanReason)
                .details(details)
                .status("OPEN")
                .build());

        long activeCount = reportRepository.countByTargetTypeAndTargetIdAndStatusIn(
                type, targetId, List.of("OPEN", "ESCALATED"));
        if (activeCount >= AUTO_ESCALATION_THRESHOLD) {
            report.setStatus("ESCALATED");
            if ("FORUM_POST".equals(type)) {
                postRepository.findById(targetId).ifPresent(post -> {
                    post.setClosed(true);
                    postRepository.save(post);
                });
            }
            if (slaEscalationService != null) {
                HelpdeskTicket ticket = slaEscalationService.createTicket(HelpdeskTicket.builder()
                        .communityId(communityId)
                        .residentId(reporterId)
                        .title("Escalated Moderation Report: " + type + " #" + targetId)
                        .description("Reason: " + cleanReason + " (" + activeCount + " reports). "
                                + (details != null ? details : ""))
                        .category("MODERATION")
                        .priority("HIGH")
                        .build());
                report.setEscalatedTicketId(ticket.getId());
            }
            report = reportRepository.save(report);
        }
        return report;
    }

    @Transactional(readOnly = true)
    public List<ContentReport> listOpenAndEscalatedReports(Long communityId) {
        List<ContentReport> open = reportRepository.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, "OPEN");
        List<ContentReport> escalated = reportRepository.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, "ESCALATED");
        return java.util.stream.Stream.concat(escalated.stream(), open.stream()).toList();
    }

    @Transactional
    public ContentReport resolveReport(Long reportId, Long moderatorId, Long communityId,
                                        boolean removeContent, String note) {
        ContentReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new ResourceNotFoundException("ContentReport", reportId));
        if (!Objects.equals(report.getCommunityId(), communityId)) {
            throw new SecurityException("Cannot moderate reports from another community");
        }
        if (removeContent && "FORUM_POST".equals(report.getTargetType())) {
            postRepository.findById(report.getTargetId()).ifPresent(post -> {
                post.setClosed(true);
                postRepository.save(post);
            });
        }
        report.setStatus(removeContent ? "RESOLVED" : "DISMISSED");
        report.setResolvedBy(moderatorId);
        report.setResolutionNote(note);
        report.setResolvedAt(LocalDateTime.now());
        return reportRepository.save(report);
    }
}
