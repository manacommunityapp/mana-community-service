package com.manacommunity.api.helpdesk.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Technician's response to one item inside an InspectionChecklist. */
@Entity
@Table(name = "helpdesk_checklist_item_response",
        indexes = @Index(name = "idx_cir_checklist", columnList = "checklist_id"))
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChecklistItemResponse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "checklist_id", nullable = false)
    private InspectionChecklist checklist;

    @Column(name = "template_item_id", nullable = false)
    private Long templateItemId;

    /** Text answer; for OK_FAIL / YES_NO this is "OK"/"FAIL"/"YES"/"NO". */
    @Column(name = "response_value", length = 500)
    private String responseValue;

    /** Pass/fail flag computed from responseValue for OK_FAIL and YES_NO items. */
    @Column(name = "passed")
    private Boolean passed;

    @Column(name = "remarks", length = 1000)
    private String remarks;

    @Column(name = "photo_url", length = 500)
    private String photoUrl;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    @PrePersist
    void onCreate() { if (answeredAt == null) answeredAt = LocalDateTime.now(); }
}
