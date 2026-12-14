package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsFanPick;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SportsFanPickRepository extends JpaRepository<SportsFanPick, Long> {

    Optional<SportsFanPick> findByMatchIdAndUserId(Long matchId, Long userId);

    List<SportsFanPick> findByMatchId(Long matchId);

    List<SportsFanPick> findByMatchIdIn(List<Long> matchIds);

    List<SportsFanPick> findByCommunityIdAndUserIdOrderByCreatedAtDesc(Long communityId, Long userId);

    List<SportsFanPick> findByCommunityIdAndUserIdAndStatusNotOrderByResolvedAtAsc(
            Long communityId, Long userId, String status);

    long countByCommunityIdAndUserIdAndPowerPickTrueAndCreatedAtAfter(
            Long communityId, Long userId, LocalDateTime after);

    List<SportsFanPick> findByCommunityIdAndStatus(Long communityId, String status);
}
