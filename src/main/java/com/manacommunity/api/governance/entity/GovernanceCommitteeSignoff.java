package com.manacommunity.api.governance.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;

@Entity
@Table(
    name = "governance_committee_signoff",
    uniqueConstraints = @UniqueConstraint(name = "uq_gov_approval_member", columnNames = {"approval_id", "member_user_id"})
)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GovernanceCommitteeSignoff {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "approval_id", nullable = false)
    private Long approvalId;

    @Column(name = "member_user_id", nullable = false)
    private Long memberUserId;

    @Column(nullable = false, length = 20)
    private String decision; // APPROVE, REJECT

    @Column(columnDefinition = "TEXT")
    private String remarks;

    @CreationTimestamp
    @Column(name = "signed_at", updatable = false)
    private OffsetDateTime signedAt;
}
