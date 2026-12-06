package com.manacommunity.api.governance.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "community_bylaw_config")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CommunityBylawConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false, unique = true)
    private Long communityId;

    @Column(name = "default_quorum_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal defaultQuorumPct = new BigDecimal("25.00");

    @Column(name = "agm_notice_days_prior", nullable = false)
    @Builder.Default
    private Integer agmNoticeDaysPrior = 14;

    @Column(name = "defaulter_cutoff_days", nullable = false)
    @Builder.Default
    private Integer defaulterCutoffDays = 90;

    /** Overdue days after which amenity bookings are paused; null or 0 means never. */
    @Column(name = "amenity_block_overdue_days")
    private Integer amenityBlockOverdueDays;

    /** Overdue days after which non-urgent helpdesk requests are paused; null or 0 means never. */
    @Column(name = "helpdesk_block_overdue_days")
    private Integer helpdeskBlockOverdueDays;

    @Column(name = "max_proxies_per_holder", nullable = false)
    @Builder.Default
    private Integer maxProxiesPerHolder = 2;

    @Column(name = "default_voting_mode", nullable = false, length = 30)
    @Builder.Default
    private String defaultVotingMode = "ONE_FLAT_ONE_VOTE";

    @Column(name = "owners_only_voting", nullable = false)
    @Builder.Default
    private Boolean ownersOnlyVoting = true;

    @Column(name = "simple_majority_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal simpleMajorityPct = new BigDecimal("50.00");

    @Column(name = "special_resolution_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal specialResolutionPct = new BigDecimal("66.67");

    @Column(name = "committee_approval_required_above", nullable = false, precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal committeeApprovalRequiredAbove = new BigDecimal("50000.00");

    @Column(name = "committee_min_approvals", nullable = false)
    @Builder.Default
    private Integer committeeMinApprovals = 3;

    @Column(name = "secret_ballot_required_for_elections", nullable = false)
    @Builder.Default
    private Boolean secretBallotRequiredForElections = true;

    @Column(name = "nomination_window_days", nullable = false)
    @Builder.Default
    private Integer nominationWindowDays = 7;

    @Column(name = "voting_window_days", nullable = false)
    @Builder.Default
    private Integer votingWindowDays = 3;

    @Column(name = "quiet_hours_start", nullable = false, length = 10)
    @Builder.Default
    private String quietHoursStart = "22:00";

    @Column(name = "quiet_hours_end", nullable = false, length = 10)
    @Builder.Default
    private String quietHoursEnd = "07:00";

    @Column(name = "pet_rules", columnDefinition = "TEXT")
    private String petRules;

    @Column(name = "renovation_rules", columnDefinition = "TEXT")
    private String renovationRules;

    @Column(name = "parking_rules", columnDefinition = "TEXT")
    private String parkingRules;

    @Column(name = "custom_rules_json", columnDefinition = "TEXT")
    private String customRulesJson;

    @Column(nullable = false)
    @Builder.Default
    private Integer version = 1;

    @Column(name = "updated_by")
    private Long updatedBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;
}
