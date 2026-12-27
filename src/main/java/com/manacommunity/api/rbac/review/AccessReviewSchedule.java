package com.manacommunity.api.rbac.review;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** How often a society's reviews start by themselves. Societies without one start theirs by hand. */
@Entity
@Table(name = "access_review_schedule")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PACKAGE)
public class AccessReviewSchedule {

    @Id
    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "every_months", nullable = false)
    private int everyMonths;

    @Column(name = "next_on", nullable = false)
    private LocalDate nextOn;

    void countFrom(LocalDate day) {
        nextOn = day.plusMonths(everyMonths);
    }
}
