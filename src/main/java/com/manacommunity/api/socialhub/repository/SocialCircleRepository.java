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
        """)
    Page<SocialCircle> discoverWithoutSearch(
            @Param("communityId") Long communityId,
            @Param("viewerId") Long viewerId,
            @Param("categoryCode") String categoryCode,
            @Param("privacyType") String privacyType,
            @Param("capabilityCode") String capabilityCode,
            Pageable pageable
    );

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
          AND LOWER(c.name) LIKE LOWER(CONCAT('%', :search, '%'))
        """)
    Page<SocialCircle> discoverWithSearch(
            @Param("communityId") Long communityId,
            @Param("viewerId") Long viewerId,
            @Param("categoryCode") String categoryCode,
            @Param("privacyType") String privacyType,
            @Param("capabilityCode") String capabilityCode,
            @Param("search") String search,
            Pageable pageable
    );

    /**
     * Routes nullable {@code search} to {@link #discoverWithoutSearch} so Hibernate 6
     * never binds an untyped null inside PostgreSQL {@code LOWER(CONCAT('%', ?, '%'))}
     * (which causes {@code ERROR: function lower(bytea) does not exist}).
     */
    default Page<SocialCircle> discover(
            Long communityId,
            Long viewerId,
            String categoryCode,
            String privacyType,
            String capabilityCode,
            String search,
            Pageable pageable
    ) {
        if (search == null || search.isBlank()) {
            return discoverWithoutSearch(communityId, viewerId, categoryCode, privacyType, capabilityCode, pageable);
        }
        return discoverWithSearch(communityId, viewerId, categoryCode, privacyType, capabilityCode, search.trim(), pageable);
    }

    @Query("""
        SELECT c FROM SocialCircle c
        JOIN SocialCircleMember m ON m.circleId = c.id
        WHERE m.user.id = :userId
          AND m.status = 'ACTIVE'
          AND c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
        ORDER BY c.createdAt DESC
        """)
    Page<SocialCircle> findMyAllCircles(
            @Param("userId") Long userId,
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

    /**
     * Source-filtered variant used by the legacy compatibility facade so kitty
     * legacy endpoints only see circles mapped to {@code kitty_circle}.
     */
    @Query("""
        SELECT c FROM SocialCircle c
        JOIN SocialCircleMember m ON m.circleId = c.id
        JOIN SocialCircleLegacyMap lm ON lm.circleId = c.id
        WHERE m.user.id = :userId
          AND m.status = 'ACTIVE'
          AND lm.sourceSystem = :sourceSystem
          AND c.community.id = :communityId
          AND c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
        ORDER BY c.createdAt DESC
        """)
    Page<SocialCircle> findMyCirclesByLegacySource(
            @Param("userId") Long userId,
            @Param("communityId") Long communityId,
            @Param("sourceSystem") String sourceSystem,
            Pageable pageable
    );

    /**
     * Source-filtered discover projection used by the legacy compatibility
     * facade. Privacy rules intentionally match the canonical hub (private and
     * invite-only circles are only visible to active members).
     */
    @Query("""
        SELECT c FROM SocialCircle c
        JOIN SocialCircleLegacyMap lm ON lm.circleId = c.id
        WHERE lm.sourceSystem = :sourceSystem
          AND c.community.id = :communityId
          AND c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
          AND (c.privacyType = 'COMMUNITY_PUBLIC' OR EXISTS (
              SELECT 1 FROM SocialCircleMember m
              WHERE m.circleId = c.id AND m.user.id = :viewerId AND m.status = 'ACTIVE'
          ))
          AND (:categoryCode IS NULL OR c.categoryCode = :categoryCode)
        ORDER BY c.createdAt DESC
        """)
    Page<SocialCircle> discoverByLegacySource(
            @Param("sourceSystem") String sourceSystem,
            @Param("communityId") Long communityId,
            @Param("viewerId") Long viewerId,
            @Param("categoryCode") String categoryCode,
            Pageable pageable
    );

    @Query("""
        SELECT c FROM SocialCircle c
        WHERE c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
          AND c.privacyType = 'COMMUNITY_PUBLIC'
          AND c.allowExternalMembers = true
          AND (:categoryCode IS NULL OR c.categoryCode = :categoryCode)
          AND (:capabilityCode IS NULL OR EXISTS (
              SELECT 1 FROM SocialCircleCapability cap
              WHERE cap.circleId = c.id
                AND cap.capabilityCode = :capabilityCode
                AND cap.enabled = true
          ))
        ORDER BY c.createdAt DESC
        """)
    Page<SocialCircle> discoverExternalOpenWithoutSearch(
            @Param("categoryCode") String categoryCode,
            @Param("capabilityCode") String capabilityCode,
            Pageable pageable
    );

    @Query("""
        SELECT c FROM SocialCircle c
        WHERE c.deletedAt IS NULL
          AND c.status = 'ACTIVE'
          AND c.privacyType = 'COMMUNITY_PUBLIC'
          AND c.allowExternalMembers = true
          AND (:categoryCode IS NULL OR c.categoryCode = :categoryCode)
          AND (:capabilityCode IS NULL OR EXISTS (
              SELECT 1 FROM SocialCircleCapability cap
              WHERE cap.circleId = c.id
                AND cap.capabilityCode = :capabilityCode
                AND cap.enabled = true
          ))
          AND LOWER(c.name) LIKE LOWER(CONCAT('%', :search, '%'))
        ORDER BY c.createdAt DESC
        """)
    Page<SocialCircle> discoverExternalOpenWithSearch(
            @Param("categoryCode") String categoryCode,
            @Param("capabilityCode") String capabilityCode,
            @Param("search") String search,
            Pageable pageable
    );

    default Page<SocialCircle> discoverExternalOpen(
            String categoryCode,
            String capabilityCode,
            String search,
            Pageable pageable
    ) {
        if (search == null || search.isBlank()) {
            return discoverExternalOpenWithoutSearch(categoryCode, capabilityCode, pageable);
        }
        return discoverExternalOpenWithSearch(categoryCode, capabilityCode, search.trim(), pageable);
    }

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
