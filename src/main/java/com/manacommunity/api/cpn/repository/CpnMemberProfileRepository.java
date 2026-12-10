package com.manacommunity.api.cpn.repository;

import com.manacommunity.api.cpn.entity.CpnMemberProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface CpnMemberProfileRepository extends JpaRepository<CpnMemberProfile, Long> {

    Optional<CpnMemberProfile> findByUserId(Long userId);

    @Query("""
            SELECT p FROM CpnMemberProfile p
            WHERE p.active = true
              AND (p.communityId IN :communityIds OR p.alumniOfCommunityId IN :communityIds)
            ORDER BY p.reputationScore DESC, p.updatedAt DESC
            """)
    List<CpnMemberProfile> findVisibleProfiles(@Param("communityIds") Collection<Long> communityIds);

    @Query("""
            SELECT p FROM CpnMemberProfile p
            WHERE p.active = true
              AND p.mentorshipAvailable = true
              AND (p.communityId IN :communityIds OR p.alumniOfCommunityId IN :communityIds)
            ORDER BY p.reputationScore DESC, p.yearsExperience DESC
            """)
    List<CpnMemberProfile> findAvailableMentors(@Param("communityIds") Collection<Long> communityIds);
}
