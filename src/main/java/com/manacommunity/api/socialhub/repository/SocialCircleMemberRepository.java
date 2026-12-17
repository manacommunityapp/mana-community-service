package com.manacommunity.api.socialhub.repository;

import com.manacommunity.api.socialhub.entity.SocialCircleMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SocialCircleMemberRepository extends JpaRepository<SocialCircleMember, Long> {

    Optional<SocialCircleMember> findByCircleIdAndUser_Id(Long circleId, Long userId);

    boolean existsByCircleIdAndUser_IdAndStatus(Long circleId, Long userId, String status);

    List<SocialCircleMember> findByCircleIdAndStatusOrderByJoinedAtAsc(Long circleId, String status);

    List<SocialCircleMember> findByCircleId(Long circleId);

    long countByCircleIdAndStatus(Long circleId, String status);

    long countByCircleIdAndStatusAndIsExternalTrue(Long circleId, String status);

    List<SocialCircleMember> findByUser_IdAndStatus(Long userId, String status);

    List<SocialCircleMember> findByUser_IdAndStatusAndRoleCodeIn(Long userId, String status, Collection<String> roleCodes);

    long countByCircleIdAndRoleCodeAndStatus(Long circleId, String roleCode, String status);
}
