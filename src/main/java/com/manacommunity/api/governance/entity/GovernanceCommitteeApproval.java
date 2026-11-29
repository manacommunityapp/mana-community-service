package com.manacommunity.api.governance.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "governance_committee_approval")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GovernanceCommitteeApproval {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "request_type", nullable = false, length = 40)
    private String requestType; // EXPENSE, VENDOR_CONTRACT, BYLAW_CHANGE, NOC_OVERRIDE, POLICY

    @Column(name = "reference_id", length = 80)
    private String referenceId;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "required_approvals", nullable = false)
    @Builder.Default
    private Integer requiredApprovals = 3;

    @Column(name = "approvals_count", nullable = false)
    @Builder.Default
    private Integer approvalsCount = 0;

    @Column(name = "rejections_count", nullable = false)
    @Builder.Default
    private Integer rejectionsCount = 0;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "PENDING"; // PENDING, APPROVED, REJECTED

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;
}
