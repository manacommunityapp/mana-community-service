package com.manacommunity.api.sports.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Links a host community's {@link SportsTournament} with an {@code ACTIVE} federated partner
 * community ({@code SPORTS_LEAGUE} or {@code FULL}) for cross-community leagues and scheduling.
 */
@Entity
@Table(
        name = "sports_tournament_federation_links",
        uniqueConstraints = @UniqueConstraint(columnNames = {"tournament_id", "partner_community_id"})
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InterCommunityTournamentLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tournament_id", nullable = false)
    private Long tournamentId;

    @Column(name = "host_community_id", nullable = false)
    private Long hostCommunityId;

    @Column(name = "partner_community_id", nullable = false)
    private Long partnerCommunityId;

    @Column(name = "federation_link_id")
    private Long federationLinkId;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "INVITED"; // INVITED | ACCEPTED | DECLINED

    @Column(name = "invited_by_user_id", nullable = false)
    private Long invitedByUserId;

    @Column(name = "responded_by_user_id")
    private Long respondedByUserId;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
