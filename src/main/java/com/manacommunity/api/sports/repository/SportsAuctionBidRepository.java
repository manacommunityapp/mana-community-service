package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsAuctionBid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SportsAuctionBidRepository extends JpaRepository<SportsAuctionBid, Long> {

    /** Highest bid for a player — used to determine current bid */
    @Query("SELECT MAX(b.bidAmount) FROM SportsAuctionBid b WHERE b.player.id = :pid")
    Optional<Long> findMaxBidForPlayer(@Param("pid") Long playerId);

    /**
     * Full bid history for a player, newest first. The team comes with it, because its name is
     * read after the query's session has closed.
     */
    @Query("SELECT b FROM SportsAuctionBid b LEFT JOIN FETCH b.team WHERE b.player.id = :pid ORDER BY b.bidAt DESC")
    List<SportsAuctionBid> findByPlayerIdOrderByBidAtDesc(@Param("pid") Long playerId);

    /** Last bid entry — tells us which team currently leads */
    @Query("SELECT b FROM SportsAuctionBid b WHERE b.player.id = :pid ORDER BY b.bidAmount DESC, b.id DESC")
    List<SportsAuctionBid> findTopBidsForPlayer(@Param("pid") Long playerId, Pageable pageable);

    @Modifying
    @Query("DELETE FROM SportsAuctionBid b WHERE b.config.id = :configId")
    int deleteByConfigId(@Param("configId") Long configId);
    
}
