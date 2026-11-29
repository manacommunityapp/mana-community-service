package com.manacommunity.api.governance.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
    name = "governance_ballot_vote",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_gov_ballot_flat", columnNames = {"ballot_id", "flat_id"}),
        @UniqueConstraint(name = "uq_gov_ballot_user", columnNames = {"ballot_id", "voter_user_id"})
    }
)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GovernanceBallotVote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ballot_id", nullable = false)
    private Long ballotId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "flat_id", nullable = false)
    private Long flatId;

    @Column(name = "voter_user_id", nullable = false)
    private Long voterUserId;

    @Column(name = "selected_option", nullable = false, length = 255)
    private String selectedOption;

    @Column(name = "weight_applied", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal weightApplied = BigDecimal.ONE;

    @Column(name = "eligibility_snapshot", columnDefinition = "TEXT")
    private String eligibilitySnapshot;

    @Column(name = "receipt_hash", nullable = false, length = 128)
    private String receiptHash;

    @CreationTimestamp
    @Column(name = "cast_at", updatable = false)
    private OffsetDateTime castAt;
}
