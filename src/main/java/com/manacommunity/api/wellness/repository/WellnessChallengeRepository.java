package com.manacommunity.api.wellness.repository;

import com.manacommunity.api.wellness.entity.WellnessChallenge;
import com.manacommunity.api.wellness.enums.WellnessEnums.ChallengeStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WellnessChallengeRepository extends JpaRepository<WellnessChallenge, Long> {
    /** A society sees its own challenges and those shared with every society. */
    @Query("SELECT c FROM WellnessChallenge c WHERE c.communityId IS NULL OR c.communityId = :communityId ORDER BY c.startDate DESC")
    List<WellnessChallenge> findVisibleTo(@Param("communityId") Long communityId);

    List<WellnessChallenge> findByStatus(ChallengeStatus status);
    List<WellnessChallenge> findByCommunityIdAndStatus(Long communityId, ChallengeStatus status);
}
