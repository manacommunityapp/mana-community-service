package com.manacommunity.api.governance.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
    name = "governance_resolution_vote",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_gov_res_flat", columnNames = {"resolution_id", "flat_id"}),
        @UniqueConstraint(name = "uq_gov_res_user", columnNames = {"resolution_id", "voter_user_id"})
    }
)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GovernanceResolutionVote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "resolution_id", nullable = false)
    private Long resolutionId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "flat_id", nullable = false)
    private Long flatId;

    @Column(name = "voter_user_id", nullable = false)
    private Long voterUserId;

    @Column(name = "vote_choice", nullable = false, length = 20)
    private String voteChoice; // FOR, AGAINST, ABSTAIN

    @Column(name = "weight_applied", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal weightApplied = BigDecimal.ONE;

    @Column(name = "receipt_hash", nullable = false, length = 128)
    private String receiptHash;

    @CreationTimestamp
    @Column(name = "cast_at", updatable = false)
    private OffsetDateTime castAt;
}
