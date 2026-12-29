package com.manacommunity.api.user.model;

import com.manacommunity.api.model.Community;

import com.manacommunity.api.model.Role;
import com.manacommunity.api.rbac.temporary.TemporaryRole;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;
import org.hibernate.envers.RelationTargetAuditMode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * BUG FIX: AppUser was an empty stub class.
 * Now fully mapped to the app_user table in the DB schema.
 * - Uses BIGSERIAL PK (Long + IDENTITY strategy)
 * - Includes all required fields: dateOfBirth, gender, role, kyc_status,
 *   govt_id_type, govt_id_number, community FK, is_active, updated_at
 * - @PrePersist / @PreUpdate hooks for audit timestamps
 */
@Entity
@Table(name = "app_user")
@Audited
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString(exclude = {"roleEntity", "community", "temporaryRoles"})
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private Long id;

    @Column(name = "organization_id")
    private Long organizationId;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false, unique = true, length = 120)
    private String email;

    @Column(nullable = false, unique = true, length = 15)
    private String phone;

    // Sensitive: never serialise out (login/registration set it via DTOs, never via AppUser JSON).
    @NotAudited
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(length = 10)
    private String gender; // MALE, FEMALE, OTHER

    // TEXT (not varchar(255)): the admin create-user form can upload a photo as
    // an inline base64 data-URI, which overflows 255 chars (SQLSTATE 22001).
    @Column(name = "profile_pic_url", columnDefinition = "TEXT")
    private String profilePicUrl;

    @Column(nullable = false, length = 255)
    @Builder.Default
    private String role = "USER";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "role_id")
    private Role roleEntity;

    /** Timestamp of the last role change — set when an admin assigns a new role. */
    @Column(name = "role_changed_at")
    private LocalDateTime roleChangedAt;

    /** ID of the admin user who last changed this user's role. */
    @Column(name = "role_changed_by")
    private Long roleChangedBy;

    /**
     * Full set of roles assigned to this user, backed by the {@code app_user_roles} join table.
     *
     * <p>This is the <em>authoritative</em> store for multi-role membership. The
     * {@link #role} string column is a denormalised mirror maintained by
     * {@link #syncRoleString()} — it exists for backward compatibility with code
     * and JWT claims that still read a comma-separated string.
     *
     * <p>Callers that add/remove roles should manipulate this set and then call
     * {@link #syncRoleString()} (or let {@link #prePersistOrUpdate()} do it).
     */
    @NotAudited
    @ManyToMany(fetch = FetchType.EAGER)
    @org.hibernate.annotations.BatchSize(size = 100)
    @JoinTable(
        name = "app_user_roles",
        joinColumns        = @JoinColumn(name = "user_id"),
        inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    @JsonIgnore
    @Builder.Default
    private Set<Role> userRoles = new LinkedHashSet<>();

    /** Roles given until a date, with those yet to start. For reading only; see {@link #temporaryRolesIn}. */
    @NotAudited
    @OneToMany(fetch = FetchType.EAGER)
    @org.hibernate.annotations.BatchSize(size = 100)
    @org.hibernate.annotations.SQLRestriction("closed_at IS NULL")
    @JoinColumn(name = "person_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    @JsonIgnore
    @Builder.Default
    private Set<TemporaryRole> temporaryRoles = new LinkedHashSet<>();

    @Column(name = "kyc_status", nullable = false, length = 20)
    @Builder.Default
    private String kycStatus = "PENDING"; // PENDING, VERIFIED, REJECTED

    @Column(name = "govt_id_type", length = 20)
    private String govtIdType; // AADHAAR, VOTER_ID, DRIVING_LICENCE

    @JsonIgnore
    @Column(name = "govt_id_number", length = 255)
    private String govtIdNumber;

    @Column(name = "flat_no", length = 20)
    private String flatNo;

    @Column(name = "block", length = 20)
    private String block;

    // ── Additional profile fields captured by the admin create-user form ──
    @Column(name = "employee_id", length = 50)
    private String employeeId; // external Resident/Employee ID (e.g. RES-9021)

    @Column(name = "tower", length = 30)
    private String tower;

    @Column(name = "resident_type", length = 30)
    private String residentType; // Resident, Non-Resident, Guest

    @Column(name = "occupancy_status", length = 30)
    private String occupancyStatus; // Owner, Tenant, Staff

    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    /**
     * The society the account's roles are held in. Switching society rewrites {@link #community}, so without this
     * the roles would move with it. Empty until the first switch: they belong to the current society.
     */
    @NotAudited
    @JsonIgnore
    @Column(name = "role_community_id")
    private Long roleCommunityId;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    // ── Notification channel preferences (set from the create-user form) ──
    @Column(name = "notify_email")
    @Builder.Default
    private Boolean notifyEmail = true;

    @Column(name = "notify_sms")
    @Builder.Default
    private Boolean notifySms = false;

    @Column(name = "notify_whatsapp")
    @Builder.Default
    private Boolean notifyWhatsapp = true;

    @Column(name = "notify_push")
    @Builder.Default
    private Boolean notifyPush = true;

    // ── Brute-force lockout (stateless session security) ──────────────────
    // Consecutive failed logins; reset to 0 on a successful login.
    @NotAudited
    @Column(name = "failed_login_attempts", nullable = false)
    @Builder.Default
    private Integer failedLoginAttempts = 0;

    // When set and in the future, login is refused until this instant.
    @NotAudited
    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    // Tokens issued prior to this instant are rejected on authentication and refresh (V137 / OWASP ASVS 3.3.1).
    @NotAudited
    @Column(name = "token_invalidated_before")
    private LocalDateTime tokenInvalidatedBefore;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Checks whether this user holds a given role.
     * Reads from the denormalised {@link #role} comma-string so it works even
     * when the {@link #userRoles} set has not been initialised (e.g. during
     * token validation without a full entity load).
     */
    public boolean hasRole(String targetRole) {
        String current = getRole();
        if (current == null || targetRole == null) return false;
        for (String r : current.split(",")) {
            if (r.trim().equalsIgnoreCase(targetRole)) return true;
        }
        return false;
    }

    /** Whether this user holds at least one of the given roles. */
    public boolean hasAnyRole(java.util.Collection<String> targetRoles) {
        return targetRoles.stream().anyMatch(this::hasRole);
    }

    // ── Which roles apply where ──────────────────────────────────────────
    // getRole(), hasRole() and effectiveUserRoles() answer for the society the account is in now. The stored
    // role string and role set are left alone, so nothing is lost by switching away and back.
    // Roles held until a date count in getRole(), hasRole() and rolesIn() for as long as they last. Code that shows
    // the roles for editing, or saves them, must use accountRole() or permanentRole(), which leave them out.

    /** Roles that mean the same in every society an account can enter. */
    private static final Set<String> HELD_ANYWHERE =
            Set.of("SUPER_ADMIN", "ROLE_SUPER_ADMIN", "USER", "MEMBER", "RESIDENT");

    /** The account's roles that apply in the current society. */
    public String getRole() {
        return rolesIn(currentCommunityId());
    }

    /** The roles as stored, for working out what applies in a society other than the current one. */
    public String accountRole() {
        return role;
    }

    /** The society the account's roles are held in; null when the account belongs to none. */
    public Long roleCommunity() {
        return roleCommunityId != null ? roleCommunityId : currentCommunityId();
    }

    /** Whether {@code communityId} is a society other than the one the account's roles are held in. */
    public boolean isAwayFrom(Long communityId) {
        Long heldIn = roleCommunity();
        return heldIn != null && communityId != null && !heldIn.equals(communityId);
    }

    /** The roles that apply in {@code communityId}, comma-separated, with those held for now only. */
    public String rolesIn(Long communityId) {
        String own = ownRolesIn(communityId);
        List<String> temporary = temporaryRolesIn(communityId);
        if (temporary.isEmpty()) {
            return own;
        }
        Set<String> all = new LinkedHashSet<>();
        if (own != null) {
            Arrays.stream(own.split(",")).map(String::trim).filter(name -> !name.isEmpty()).forEach(all::add);
        }
        all.addAll(temporary);
        return String.join(", ", all);
    }

    /** {@link #getRole()} without the roles held until a date. */
    public String permanentRole() {
        return ownRolesIn(currentCommunityId());
    }

    /** The roles held until a date that apply in {@code communityId} at this moment, in upper case. */
    public List<String> temporaryRolesIn(Long communityId) {
        if (communityId == null || temporaryRoles == null || temporaryRoles.isEmpty()) {
            return List.of();
        }
        LocalDateTime now = LocalDateTime.now();
        return temporaryRoles.stream()
                .filter(held -> communityId.equals(held.getCommunityId()) && held.appliesAt(now))
                .map(held -> held.getRoleName().toUpperCase(Locale.ROOT)).distinct().sorted().toList();
    }

    private String ownRolesIn(Long communityId) {
        if (role == null || !isAwayFrom(communityId)) {
            return role;
        }
        Set<String> applicable = Arrays.stream(role.split(","))
                .map(String::trim)
                .filter(name -> HELD_ANYWHERE.contains(name.toUpperCase(Locale.ROOT)))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        rolesOf(communityId).forEach(r -> applicable.add(r.getName()));
        return applicable.isEmpty() ? "USER" : String.join(", ", applicable);
    }

    /** {@link #userRoles} without the roles that belong to another society. For reading only. */
    public Set<Role> effectiveUserRoles() {
        Long current = currentCommunityId();
        if (userRoles == null || !isAwayFrom(current)) {
            return userRoles;
        }
        return userRoles.stream()
                .filter(r -> r.getName() != null && (current.equals(r.getCommunityId())
                        || HELD_ANYWHERE.contains(r.getName().toUpperCase(Locale.ROOT))))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Call before moving the account to another society, so that its roles stay where they are. */
    public void rememberRoleCommunity() {
        if (roleCommunityId == null) {
            roleCommunityId = currentCommunityId();
        }
    }

    private java.util.stream.Stream<Role> rolesOf(Long communityId) {
        return userRoles == null ? java.util.stream.Stream.empty()
                : userRoles.stream().filter(r -> r.getName() != null && communityId.equals(r.getCommunityId()));
    }

    private Long currentCommunityId() {
        return community != null ? community.getId() : null;
    }

    /**
     * Rebuilds the {@link #role} comma-string from the {@link #userRoles} set.
     * Call this after modifying {@code userRoles} to keep both representations
     * in sync before saving the entity.
     * <p>If {@code userRoles} is empty the string is left unchanged so that a
     * caller that sets only the string (legacy code path) is not overwritten.
     */
    public void syncRoleString() {
        if (userRoles == null || userRoles.isEmpty()) return;
        role = userRoles.stream()
                .map(Role::getName)
                .sorted()
                .collect(Collectors.joining(", "));
    }

    @PrePersist
    protected void onCreate() {
        syncRoleString();
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        syncRoleString();
        updatedAt = LocalDateTime.now();
    }

    public String getUsername() {
        return email != null ? email : (fullName != null ? fullName : "User");
    }

    @JsonIgnore
    public String getName() {
        return fullName;
    }
}
