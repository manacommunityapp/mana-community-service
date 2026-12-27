package com.manacommunity.api.rbac.review;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** One role of one person, or the permissions given to them individually, as held when the review started. */
@Entity
@Table(name = "access_review_item")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AccessReviewItem {

    public enum Decision {
        KEEP, REMOVE,
        /** Lost in another way before anyone decided. */
        GONE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "review_id", nullable = false)
    private Long reviewId;

    @Column(name = "person_id", nullable = false)
    private Long personId;

    /** Null for the permissions given to the person individually. */
    @Column(name = "role_name")
    private String roleName;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Decision decision;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    void decide(Decision outcome, Long by, LocalDateTime at) {
        decision = outcome;
        decidedBy = by;
        decidedAt = at;
    }
}
