package com.manacommunity.api.sports.challenge;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SportsOpenChallengeRepository extends JpaRepository<SportsOpenChallenge, Long> {
    List<SportsOpenChallenge> findTop100ByCommunityIdAndStatusInOrderByCreatedAtDesc(
            Long communityId, Collection<SportsOpenChallenge.Status> statuses);
}
