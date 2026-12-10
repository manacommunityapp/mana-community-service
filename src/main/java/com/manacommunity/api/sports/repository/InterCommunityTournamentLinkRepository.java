package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.InterCommunityTournamentLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InterCommunityTournamentLinkRepository extends JpaRepository<InterCommunityTournamentLink, Long> {

    List<InterCommunityTournamentLink> findByTournamentIdOrderByCreatedAtDesc(Long tournamentId);

    Optional<InterCommunityTournamentLink> findByTournamentIdAndPartnerCommunityId(Long tournamentId, Long partnerCommunityId);

    @Query("""
            SELECT l FROM InterCommunityTournamentLink l
            WHERE l.partnerCommunityId = :communityId AND l.status IN ('INVITED', 'ACCEPTED')
            ORDER BY l.createdAt DESC
            """)
    List<InterCommunityTournamentLink> findPartnerInvitationsAndAccepted(@Param("communityId") Long communityId);

    @Query("""
            SELECT l FROM InterCommunityTournamentLink l
            WHERE l.hostCommunityId = :communityId AND l.status IN ('INVITED', 'ACCEPTED')
            ORDER BY l.createdAt DESC
            """)
    List<InterCommunityTournamentLink> findHostedFederatedLinks(@Param("communityId") Long communityId);
}
