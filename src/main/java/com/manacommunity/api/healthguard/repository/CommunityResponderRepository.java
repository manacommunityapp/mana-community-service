package com.manacommunity.api.healthguard.repository;

import com.manacommunity.api.healthguard.entity.CommunityResponder;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.ResponderAvailability;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CommunityResponderRepository extends JpaRepository<CommunityResponder, Long> {
    Optional<CommunityResponder> findByUserId(Long userId);

    /** User ids of active responders with this availability who live in the given society. */
    @Query("""
            SELECT r.userId FROM CommunityResponder r, AppUser u
            WHERE u.id = r.userId AND u.community.id = :communityId
              AND r.isActive = true AND r.availabilityStatus = :status
            """)
    List<Long> findActiveResponderUserIdsInCommunity(@Param("communityId") Long communityId,
                                                     @Param("status") ResponderAvailability status);

    @Query("""
            SELECT COUNT(r) FROM CommunityResponder r, AppUser u
            WHERE u.id = r.userId AND u.community.id = :communityId
              AND r.isActive = true AND r.availabilityStatus = :status
            """)
    long countActiveRespondersInCommunity(@Param("communityId") Long communityId,
                                          @Param("status") ResponderAvailability status);
}
