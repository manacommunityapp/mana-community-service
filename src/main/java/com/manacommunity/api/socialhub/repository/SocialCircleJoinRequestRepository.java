package com.manacommunity.api.socialhub.repository;

import com.manacommunity.api.socialhub.entity.SocialCircleJoinRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SocialCircleJoinRequestRepository extends JpaRepository<SocialCircleJoinRequest, Long> {

    List<SocialCircleJoinRequest> findByCircleIdAndStatusOrderByCreatedAtAsc(Long circleId, String status);

    Optional<SocialCircleJoinRequest> findByCircleIdAndUserIdAndStatus(Long circleId, Long userId, String status);

    Optional<SocialCircleJoinRequest> findByIdAndCircleId(Long id, Long circleId);

    long countByCircleIdAndStatus(Long circleId, String status);

    long countByCircleIdInAndStatus(Collection<Long> circleIds, String status);
}
