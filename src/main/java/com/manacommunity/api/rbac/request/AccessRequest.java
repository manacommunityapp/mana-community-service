package com.manacommunity.api.rbac.request;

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

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A person asking for a role in their society. */
@Entity
@Table(name = "access_request")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AccessRequest {

    public enum Status { PENDING, APPROVED, DECLINED, WITHDRAWN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false, updatable = false)
    private Long communityId;

    @Column(name = "person_id", nullable = false, updatable = false)
    private Long personId;

    @Column(name = "role_name", nullable = false, updatable = false)
    private String roleName;

    @Column(nullable = false, updatable = false, length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    /** The last day it is wanted for; once approved, the last day it was given for. Null means without an end date. */
    @Column(name = "until_date")
    private LocalDate until;

    @Column(name = "asked_at", nullable = false, updatable = false)
    private LocalDateTime askedAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    void giveUntil(LocalDate day) {
        until = day;
    }

    void close(Status outcome, Long by, String note) {
        status = outcome;
        decidedBy = by;
        decidedAt = LocalDateTime.now();
        decisionNote = note;
    }
}
