package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsFanBadge;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SportsFanBadgeRepository extends JpaRepository<SportsFanBadge, Long> {

    List<SportsFanBadge> findByCommunityIdAndUserIdOrderByEarnedAtDesc(Long communityId, Long userId);

    List<SportsFanBadge> findByCommunityId(Long communityId);

    boolean existsByCommunityIdAndUserIdAndBadgeCode(Long communityId, Long userId, String badgeCode);
}
