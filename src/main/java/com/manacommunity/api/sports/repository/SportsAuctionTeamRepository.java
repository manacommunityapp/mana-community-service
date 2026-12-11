package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsAuctionTeam;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SportsAuctionTeamRepository extends JpaRepository<SportsAuctionTeam, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM SportsAuctionTeam t WHERE t.id = :id")
    java.util.Optional<SportsAuctionTeam> findByIdForUpdate(@Param("id") Long id);
    List<SportsAuctionTeam> findByConfigIdOrderByTeamName(Long configId);

    @EntityGraph(attributePaths = "players")
    @Query("SELECT t FROM SportsAuctionTeam t WHERE t.id = :id")
    java.util.Optional<SportsAuctionTeam> findByIdWithPlayers(@Param("id") Long id);

    @EntityGraph(attributePaths = "players")
    @Query("SELECT DISTINCT t FROM SportsAuctionTeam t WHERE t.config.id = :configId ORDER BY t.teamName")
    List<SportsAuctionTeam> findByConfigIdWithPlayers(@Param("configId") Long configId);

    @Query("SELECT t FROM SportsAuctionTeam t WHERE t.event.id = :eventId ORDER BY t.teamName")
    List<SportsAuctionTeam> findByEventIdOrderByTeamName(@Param("eventId") Long eventId);

    long countByConfigId(Long configId);

    @org.springframework.data.jpa.repository.Query("SELECT COALESCE(SUM(t.totalBudget), 0) FROM SportsAuctionTeam t WHERE t.config.id = :configId")
    long sumBudgetByConfigId(@org.springframework.data.repository.query.Param("configId") Long configId);

    @org.springframework.data.jpa.repository.Query("SELECT COALESCE(SUM(t.spent), 0) FROM SportsAuctionTeam t WHERE t.config.id = :configId")
    long sumSpentByConfigId(@org.springframework.data.repository.query.Param("configId") Long configId);

    @EntityGraph(attributePaths = "players")
    java.util.Optional<SportsAuctionTeam> findByConfigIdAndOwnerUserId(Long configId, Long ownerUserId);
    @EntityGraph(attributePaths = "players")
    List<SportsAuctionTeam> findByConfigIdAndCaptainNominationTrue(Long configId);
    @EntityGraph(attributePaths = "players")
    List<SportsAuctionTeam> findByOwnerUserIdOrCaptainUserId(Long ownerUserId, Long captainUserId);
}
