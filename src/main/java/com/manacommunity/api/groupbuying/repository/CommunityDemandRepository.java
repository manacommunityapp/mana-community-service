package com.manacommunity.api.groupbuying.repository;

import com.manacommunity.api.groupbuying.model.CommunityDemand;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

@Repository
public interface CommunityDemandRepository extends JpaRepository<CommunityDemand, Long> {
    List<CommunityDemand> findByCommunityIdOrderByUpvotesCountDesc(Long communityId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from CommunityDemand d where d.id = :id")
    Optional<CommunityDemand> findByIdForUpdate(@Param("id") Long id);

    @Modifying
    @Query(value = "INSERT INTO manacommunity.group_buy_demand_votes (demand_id, user_id) "
            + "VALUES (:demandId, :userId) ON CONFLICT (demand_id, user_id) DO NOTHING", nativeQuery = true)
    int insertVote(@Param("demandId") Long demandId, @Param("userId") Long userId);

    @Query(value = "SELECT v.demand_id FROM manacommunity.group_buy_demand_votes v "
            + "JOIN manacommunity.group_buy_demand d ON d.id = v.demand_id "
            + "WHERE v.user_id = :userId AND d.community_id = :communityId", nativeQuery = true)
    List<Long> findVotedDemandIds(@Param("communityId") Long communityId, @Param("userId") Long userId);
}
