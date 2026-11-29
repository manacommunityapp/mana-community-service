package com.manacommunity.api.helpdesk.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** A single execution instance of a ChecklistTemplate by a technician. */
@Entity
@Table(name = "helpdesk_inspection_checklist",
        indexes = {
                @Index(name = "idx_ic_community", columnList = "community_id"),
                @Index(name = "idx_ic_template", columnList = "template_id"),
                @Index(name = "idx_ic_technician", columnList = "technician_id")
        })
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InspectionChecklist {

    public enum ChecklistStatus { PENDING, IN_PROGRESS, COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private ChecklistTemplate template;

    /** Technician who performed the inspection. */
    @Column(name = "technician_id")
    private Long technicianId;

    /** Optional link to the PM helpdesk ticket that triggered this inspection. */
    @Column(name = "linked_ticket_id")
    private Long linkedTicketId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ChecklistStatus status = ChecklistStatus.PENDING;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "overall_remarks", length = 1000)
    private String overallRemarks;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @OneToMany(mappedBy = "checklist", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<ChecklistItemResponse> responses = new ArrayList<>();

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
