package com.manacommunity.api.community.join;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CommunityJoinRequestRepository extends JpaRepository<CommunityJoinRequest, Long> {
    Optional<CommunityJoinRequest> findByCommunityIdAndUserIdAndStatus(Long communityId, Long userId, String status);

    List<CommunityJoinRequest> findByCommunityIdAndStatusOrderByCreatedAtAsc(Long communityId, String status);

    List<CommunityJoinRequest> findTop20ByUserIdOrderByCreatedAtDesc(Long userId);
}
