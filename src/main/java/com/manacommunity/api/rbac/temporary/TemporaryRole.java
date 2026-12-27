package com.manacommunity.api.rbac.temporary;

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

/** A role a person holds in one society between two moments, on top of the roles stored on the account. */
@Entity
@Table(name = "temporary_role")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class TemporaryRole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false, updatable = false)
    private Long communityId;

    @Column(name = "person_id", nullable = false, updatable = false)
    private Long personId;

    @Column(name = "role_name", nullable = false, updatable = false)
    private String roleName;

    @Column(name = "starts_at", nullable = false, updatable = false)
    private LocalDateTime startsAt;

    /** The first moment the role no longer applies, whether or not it has been closed by then. */
    @Column(name = "ends_at", nullable = false)
    private LocalDateTime endsAt;

    @Column(name = "given_by", updatable = false)
    private Long givenBy;

    @Column(name = "given_at", nullable = false, updatable = false)
    private LocalDateTime givenAt;

    @Column(name = "reminded_at")
    private LocalDateTime remindedAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    public boolean appliesAt(LocalDateTime moment) {
        return closedAt == null && !startsAt.isAfter(moment) && endsAt.isAfter(moment);
    }

    /** The last day on which it applies. */
    public LocalDate lastDay() {
        return endsAt.toLocalDate().minusDays(1);
    }

    /** @param reminded when nobody needs reminding any more, or null to remind them before the new end */
    void endAfter(LocalDate day, LocalDateTime reminded) {
        endsAt = day.plusDays(1).atStartOfDay();
        remindedAt = reminded;
    }

    void reminded(LocalDateTime at) {
        remindedAt = at;
    }

    void close(LocalDateTime at) {
        closedAt = at;
    }
}
