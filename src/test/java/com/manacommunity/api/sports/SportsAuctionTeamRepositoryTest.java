package com.manacommunity.api.sports;

import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;
import com.manacommunity.api.support.BaseRepositoryTest;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GET /api/auction/teams/nominated/{eventId} returned a 500: the controller
 * calls toResponse() -> team.getPlayers() AFTER the service's @Transactional
 * boundary has closed, so a lazily-fetched "players" collection throws
 * LazyInitializationException there. findByConfigIdWithPlayers (used
 * elsewhere) already eager-fetches players via @EntityGraph;
 * findByConfigIdAndCaptainNominationTrue didn't. This proves it now does.
 */
class SportsAuctionTeamRepositoryTest extends BaseRepositoryTest {

    @Autowired private SportsMetaRepository sportMetaRepo;
    @Autowired private SportsAuctionConfigRepository configRepo;
    @Autowired private SportsAuctionTeamRepository teamRepo;

    @Test
    @DisplayName("findByConfigIdAndCaptainNominationTrue eagerly fetches players")
    void findByConfigIdAndCaptainNominationTrue_fetchesPlayersEagerly() {
        SportsMeta sport = sportMetaRepo.save(SportsMeta.builder().name("Cricket").build());

        SportsAuctionConfig config = configRepo.save(SportsAuctionConfig.builder()
                .sport(sport)
                .seasonName("Season 1")
                .auctionFormat(SportsAuctionConfig.AuctionFormat.OPEN_AUCTION)
                .totalTeams(8)
                .totalPlayers(80)
                .budgetPerTeam(100000L)
                .basePrice(1000)
                .bidIncrementDefault(500)
                .bidIncrementThreshold(10000L)
                .bidIncrementAbove(1000)
                .bidTimerSeconds(30)
                .rtmEnabled(false)
                .unsoldRule(SportsAuctionConfig.UnsoldRule.ROTATION_AUCTION)
                .status(SportsAuctionConfig.AuctionStatus.DRAFT)
                .build());

        teamRepo.save(SportsAuctionTeam.builder()
                .config(config)
                .teamName("Challengers")
                .totalBudget(10000L)
                .remainingBudget(10000L)
                .spent(0L)
                .captainNomination(true)
                .build());

        List<SportsAuctionTeam> nominated = teamRepo.findByConfigIdAndCaptainNominationTrue(config.getId());

        assertThat(nominated).hasSize(1);
        assertThat(Hibernate.isInitialized(nominated.get(0).getPlayers()))
                .as("players must already be initialized so the controller can read it after the transaction closes")
                .isTrue();
    }
}
