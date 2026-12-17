package com.manacommunity.api.socialhub.repository;

import com.manacommunity.api.socialhub.entity.SocialCircle;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SocialCircleRepository extends JpaRepository<SocialCircle, Long> {

    Optional<SocialCircle> findByIdAndDeletedAtIsNull(Long id);

    List<SocialCircle> findByIdInAndDeletedAtIsNull(Collection<Long> ids);

    List<SocialCircle> findByCommunity_IdAndStatusAndDeletedAtIsNull(Long communityId, String status);

    long countByCommunity_IdAndStatusAndDeletedAtIsNull(Long communityId, String status);

    @Query("""
        SELECT c FROM SocialCircle c
        WHERE c.community.id = :communityId
          AND c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
          AND (c.privacyType = 'COMMUNITY_PUBLIC' OR EXISTS (
              SELECT 1 FROM SocialCircleMember m
              WHERE m.circleId = c.id AND m.user.id = :viewerId AND m.status = 'ACTIVE'
          ))
          AND (:categoryCode IS NULL OR c.categoryCode = :categoryCode)
          AND (:privacyType IS NULL OR c.privacyType = :privacyType)
          AND (:capabilityCode IS NULL OR EXISTS (
              SELECT 1 FROM SocialCircleCapability cap
              WHERE cap.circleId = c.id
                AND cap.capabilityCode = :capabilityCode
                AND cap.enabled = true
          ))
          AND (:search IS NULL OR LOWER(c.name) LIKE LOWER(CONCAT('%', :search, '%')))
        """)
    Page<SocialCircle> discover(
            @Param("communityId") Long communityId,
            @Param("viewerId") Long viewerId,
            @Param("categoryCode") String categoryCode,
            @Param("privacyType") String privacyType,
            @Param("capabilityCode") String capabilityCode,
            @Param("search") String search,
            Pageable pageable
    );

    @Query("""
        SELECT c FROM SocialCircle c
        JOIN SocialCircleMember m ON m.circleId = c.id
        WHERE m.user.id = :userId
          AND m.status = 'ACTIVE'
          AND c.community.id = :communityId
          AND c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
        ORDER BY c.createdAt DESC
        """)
    Page<SocialCircle> findMyCircles(
            @Param("userId") Long userId,
            @Param("communityId") Long communityId,
            Pageable pageable
    );

    @Query("""
        SELECT COUNT(c) FROM SocialCircle c
        JOIN SocialCircleMember m ON m.circleId = c.id
        WHERE m.user.id = :userId
          AND m.status = 'ACTIVE'
          AND c.community.id = :communityId
          AND c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
        """)
    long countMyCircles(@Param("userId") Long userId, @Param("communityId") Long communityId);

    @Query("""
        SELECT COUNT(c) FROM SocialCircle c
        WHERE c.community.id = :communityId
          AND c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
          AND (c.privacyType = 'COMMUNITY_PUBLIC' OR EXISTS (
              SELECT 1 FROM SocialCircleMember m
              WHERE m.circleId = c.id AND m.user.id = :viewerId AND m.status = 'ACTIVE'
          ))
        """)
    long countDiscoverable(@Param("communityId") Long communityId, @Param("viewerId") Long viewerId);
}
