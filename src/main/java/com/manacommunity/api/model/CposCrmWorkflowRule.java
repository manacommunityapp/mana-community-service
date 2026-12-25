package com.manacommunity.api.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "cpos_crm_workflow_rule")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmWorkflowRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "trigger_event", nullable = false, length = 60)
    private String triggerEvent; // LEAD_CREATED | STAGE_CHANGED | SITE_VISIT_SCHEDULED | STALE_ALERT

    @Column(name = "condition_stage", length = 60)
    private String conditionStage;

    @Column(name = "condition_min_budget_lakhs")
    private Integer conditionMinBudgetLakhs;

    @Column(name = "action_type", nullable = false, length = 60)
    private String actionType; // SEND_WHATSAPP | SEND_EMAIL | ASSIGN_AGENT | ADD_TAG | LOG_TASK

    @Column(name = "action_config_json", columnDefinition = "TEXT")
    private String actionConfigJson;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "execution_count", nullable = false)
    @Builder.Default
    private int executionCount = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
