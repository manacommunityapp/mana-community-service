package com.manacommunity.api.sports.model;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A request from a player to pair with a registration that is sitting in the
 * open partner pool ("looking for partner").
 *
 * <p>Lifecycle: {@code REQUESTED -> ACCEPTED | DECLINED | CANCELLED | EXPIRED}.
 * The pool itself is represented on {@link SportsEventRegistration#getLookingForPartner()};
 * this entity only records the individual asks, so several players can request the
 * same open slot and the first acceptance wins.</p>
 */
@Entity
@Table(name = "sports_partner_request")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsPartnerRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private SportsEvent event;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    /** The solo registration that is looking for a partner. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_registration_id", nullable = false)
    private SportsEventRegistration targetRegistration;

    /** The player asking to join. Exactly one of requester / requesterFamilyMember is set. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requester_user_id")
    private AppUser requester;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requester_family_member_id")
    private FamilyMember requesterFamilyMember;

    @Column(name = "message", length = 500)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20)
    @Builder.Default
    private PartnerRequestStatus status = PartnerRequestStatus.REQUESTED;

    @Column(name = "decline_reason", length = 500)
    private String declineReason;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "responded_at")
    private LocalDateTime respondedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "responded_by_user_id")
    private AppUser respondedBy;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (status == null) {
            status = PartnerRequestStatus.REQUESTED;
        }
    }

    public boolean isExpired() {
        return expiresAt != null && expiresAt.isBefore(LocalDateTime.now());
    }

    public enum PartnerRequestStatus {
        REQUESTED,
        ACCEPTED,
        DECLINED,
        CANCELLED,
        EXPIRED
    }
}
