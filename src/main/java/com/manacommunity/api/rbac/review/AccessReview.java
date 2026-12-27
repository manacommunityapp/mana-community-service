package com.manacommunity.api.rbac.review;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One round of deciding who keeps which role in a society. At most one is open at a time. */
@Entity
@Table(name = "access_review")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AccessReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    /** Null when the schedule started it. */
    @Column(name = "started_by")
    private Long startedBy;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    /** The last day to decide. Nothing is taken away when it passes. */
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;

    /** 1 once people were reminded before the due day, 2 once they were told that it has passed. */
    @Column(nullable = false)
    private int reminders;

    @Column(name = "finished_by")
    private Long finishedBy;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    public boolean isOpen() {
        return finishedAt == null;
    }

    void reminded(int count) {
        reminders = count;
    }

    void finish(Long by, LocalDateTime at) {
        finishedBy = by;
        finishedAt = at;
    }
}
