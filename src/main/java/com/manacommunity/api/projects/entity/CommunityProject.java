package com.manacommunity.api.projects.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "cp_project")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CommunityProject {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false, length = 30)
    private String category;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false, length = 10)
    private String priority;

    @Column(name = "governance_proposal_id", length = 60)
    private String governanceProposalId;

    @Column(name = "governance_resolution_id", length = 60)
    private String governanceResolutionId;

    @Column(name = "project_manager", length = 160)
    private String projectManager;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "target_date", nullable = false)
    private LocalDate targetDate;

    @Column(name = "completed_date")
    private LocalDate completedDate;

    @Column(name = "approved_budget", nullable = false, precision = 14, scale = 2)
    private BigDecimal approvedBudget;

    @Column(name = "funding_source", nullable = false, length = 30)
    private String fundingSource;

    @Column(name = "approved_by", length = 160)
    private String approvedBy;

    @Column(name = "approved_date")
    private LocalDate approvedDate;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
