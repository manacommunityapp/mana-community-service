package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsMatchmakingProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SportsMatchmakingProfileRepository extends JpaRepository<SportsMatchmakingProfile, Long> {
    List<SportsMatchmakingProfile> findByCommunityIdOrderByUpdatedAtDesc(Long communityId);
    Optional<SportsMatchmakingProfile> findByCommunityIdAndUserId(Long communityId, Long userId);
}
