package com.manacommunity.api.rbac.history;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One change to a role, or to what a person holds. Written once and never changed. */
@Entity
@Table(name = "role_change", indexes = @Index(name = "idx_role_change_community", columnList = "community_id, changed_at"))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RoleChange {

    public enum Kind {
        ROLE_CREATED, ROLE_DELETED,
        PERMISSIONS_CHANGED,
        /** The role follows the shared or built-in settings again. */
        PERMISSIONS_RESET,
        PERSON_ROLES_CHANGED, PERSON_PERMISSIONS_CHANGED,
        /** A role held until a date: given, given another end date, ended by hand, and over by itself. */
        TEMPORARY_ROLE_GIVEN, TEMPORARY_ROLE_CHANGED, TEMPORARY_ROLE_ENDED, TEMPORARY_ROLE_EXPIRED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Null for the shared templates every society starts from. */
    @Column(name = "community_id")
    private Long communityId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private Kind kind;

    @Column(name = "role_name")
    private String roleName;

    @Column(name = "person_id")
    private Long personId;

    /** One name per line, with a line break before the first and after the last, so that a whole name can be found. */
    @Column(columnDefinition = "text")
    private String added;

    @Column(columnDefinition = "text")
    private String removed;

    /** The last day of a role held until a date. */
    @Column(name = "until_date")
    private LocalDate until;

    /** Null when nobody was signed in. */
    @Column(name = "changed_by")
    private Long changedBy;

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;
}
