package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsAuctionSessionLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SportsAuctionSessionLogRepository extends JpaRepository<SportsAuctionSessionLog, Long> {

    @Query("SELECT l FROM SportsAuctionSessionLog l WHERE l.config.id = :configId ORDER BY l.id DESC")
    List<SportsAuctionSessionLog> findByConfigIdOrderByIdDesc(@Param("configId") Long configId);
}
