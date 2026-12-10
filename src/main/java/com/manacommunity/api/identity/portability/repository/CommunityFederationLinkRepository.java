package com.manacommunity.api.identity.portability.repository;

import com.manacommunity.api.identity.portability.entity.CommunityFederationLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CommunityFederationLinkRepository extends JpaRepository<CommunityFederationLink, Long> {

    @Query("SELECT f FROM CommunityFederationLink f WHERE (f.communityIdA = :communityId OR f.communityIdB = :communityId) AND f.status = 'ACTIVE'")
    List<CommunityFederationLink> findActiveByCommunity(@Param("communityId") Long communityId);

    @Query("SELECT f FROM CommunityFederationLink f WHERE (f.communityIdA = :communityId OR f.communityIdB = :communityId) AND f.status = 'ACTIVE' AND f.linkType IN :linkTypes")
    List<CommunityFederationLink> findActiveByCommunityAndLinkTypes(
            @Param("communityId") Long communityId,
            @Param("linkTypes") Collection<String> linkTypes);

    @Query("SELECT f FROM CommunityFederationLink f WHERE (f.communityIdA = :communityId OR f.communityIdB = :communityId)")
    List<CommunityFederationLink> findAllByCommunity(@Param("communityId") Long communityId);

    Optional<CommunityFederationLink> findByCommunityIdAAndCommunityIdBAndLinkType(
            Long communityIdA, Long communityIdB, String linkType);

    Optional<CommunityFederationLink> findByIdAndStatus(Long id, String status);
}
