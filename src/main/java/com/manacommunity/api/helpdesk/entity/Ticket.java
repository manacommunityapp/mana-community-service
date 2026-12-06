package com.manacommunity.api.helpdesk.entity;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "helpdesk_ticket")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Ticket extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_number", nullable = false, unique = true, length = 15)
    private String ticketNumber;

    @Column(nullable = false, length = 200)
    private String subject;

    @Column(nullable = false, length = 3000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private TicketCategory category = TicketCategory.GENERAL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    @Builder.Default
    private TicketPriority priority = TicketPriority.MEDIUM;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private TicketStatus status = TicketStatus.OPEN;

    @Column(name = "admin_remarks", length = 2000)
    private String adminRemarks;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "raised_by", nullable = false)
    private AppUser raisedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_to")
    private AppUser assignedTo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(name = "sla_due_at")
    private LocalDateTime slaDueAt;

    @Column(name = "preferred_time_slot", length = 120)
    private String preferredTimeSlot;

    @Column(name = "scheduled_at")
    private LocalDateTime scheduledAt;

    @Column(name = "location_area", length = 120)
    private String locationArea;

    /** Department of the society category the ticket was raised under. */
    @Column(length = 80)
    private String department;

    @Column(name = "hold_reason", length = 500)
    private String holdReason;

    @Column(name = "held_at")
    private LocalDateTime heldAt;

    /** Minutes spent on hold so far; they do not count towards escalation. */
    @Column(name = "held_minutes")
    private Long heldMinutes;

    @Column(name = "sub_category", length = 80)
    private String subCategory;

    @Column(name = "closure_otp", length = 6)
    private String closureOtp;

    @Column(name = "is_escalated", nullable = false)
    @Builder.Default
    private boolean escalated = false;

    @Column(name = "escalated_at")
    private LocalDateTime escalatedAt;

    @Column(name = "escalation_level", nullable = false)
    @Builder.Default
    private int escalationLevel = 0;

    @Column(name = "satisfaction_rating")
    private Integer satisfactionRating; // 1 to 5

    @Column(name = "feedback_remarks", length = 1000)
    private String feedbackRemarks;

    @Column(name = "resident_signoff", nullable = false)
    @Builder.Default
    private boolean residentSignoff = false;

    @Column(name = "resident_signoff_at")
    private LocalDateTime residentSignoffAt;

    @Column(name = "attachments", length = 2000)
    private String attachments; // Comma-separated or JSON array of URLs

    @OneToMany(mappedBy = "ticket", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    @Builder.Default
    private List<TicketComment> comments = new ArrayList<>();

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "ai_classification_json", columnDefinition = "TEXT")
    private String aiClassificationJson;

    @Column(name = "urgency_score", nullable = false)
    @Builder.Default
    private int urgencyScore = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "sla_status", nullable = false, length = 20)
    @Builder.Default
    private SlaStatus slaStatus = SlaStatus.ON_TRACK;

    @Column(name = "resolution_notes", columnDefinition = "TEXT")
    private String resolutionNotes;

    @Column(name = "resolution_proof_url", length = 1000)
    private String resolutionProofUrl;

    @Column(name = "resolution_code", length = 10)
    private String resolutionCode;

    @Column(name = "reopen_count", nullable = false)
    @Builder.Default
    private int reopenCount = 0;

    @Column(name = "last_escalated_at")
    private LocalDateTime lastEscalatedAt;

    public enum TicketCategory { GENERAL, PLUMBING, ELECTRICAL, CARPENTRY, SECURITY, PARKING, NOISE, CLEANLINESS, ELEVATOR, OTHER }
    public enum TicketPriority { LOW, MEDIUM, HIGH, CRITICAL }
    public enum TicketStatus { OPEN, IN_PROGRESS, ON_HOLD, RESOLVED, CLOSED, REJECTED }
    public enum SlaStatus { ON_TRACK, AT_RISK, BREACHED }
}
