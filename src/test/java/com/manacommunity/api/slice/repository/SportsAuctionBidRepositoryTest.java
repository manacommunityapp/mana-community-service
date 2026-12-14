package com.manacommunity.api.slice.repository;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.model.SportsAuctionBid;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.repository.SportsAuctionBidRepository;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SportsAuctionBidRepository")
class SportsAuctionBidRepositoryTest extends BaseRepositoryTest {

    @Autowired SportsAuctionBidRepository bidRepo;
    @Autowired TestEntityManager em;

    @Test
    @DisplayName("bid history can be turned into a response after the query's session is gone")
    void historyCarriesWhatTheResponseReads() {
        Community community = em.persist(TestDataBuilder.community(null, "BIDHIST1"));
        AppUser bidder = TestDataBuilder.appUser(null, "bidder@test.com", "ADMIN");
        bidder.setCommunity(community);
        em.persist(bidder);
        SportsMeta sport = em.persist(SportsMeta.builder().name("Cricket").build());
        SportsAuctionConfig config = em.persist(SportsAuctionConfig.builder()
                .sport(sport).community(community).seasonName("Season")
                .auctionFormat(SportsAuctionConfig.AuctionFormat.values()[0])
                .totalTeams(2).totalPlayers(10).basePrice(1000).bidIncrementDefault(100)
                .bidIncrementThreshold(10000L).bidIncrementAbove(500).squadLimit(11)
                .budgetPerTeam(100000L).bidTimerSeconds(30).rtmEnabled(false)
                .unsoldRule(SportsAuctionConfig.UnsoldRule.values()[0])
                .status(SportsAuctionConfig.AuctionStatus.values()[0])
                .build());
        SportsAuctionTeam team = em.persist(SportsAuctionTeam.builder()
                .config(config).community(community).teamName("Falcons").colorHex("#000000")
                .totalBudget(100000L).remainingBudget(100000L).spent(0L).build());
        SportsAuctionPlayer player = em.persist(SportsAuctionPlayer.builder()
                .config(config).community(community).playerName("Asha").statsJson("{}").category("Batsman").basePrice(1000).queueOrder(1)
                .status(SportsAuctionPlayer.PlayerStatus.values()[0]).build());
        em.persist(SportsAuctionBid.builder()
                .config(config).player(player).team(team).bidByUser(bidder).bidAmount(1500L).incrementUsed(100)
                .bidAt(java.time.LocalDateTime.now()).build());
        em.flush();
        em.clear();

        List<SportsAuctionBid> history = bidRepo.findByPlayerIdOrderByBidAtDesc(player.getId());
        // The controller maps these outside the service's transaction.
        em.clear();

        assertThat(history).singleElement().satisfies(bid -> {
            assertThat(bid.getTeam().getTeamName()).isEqualTo("Falcons");
            assertThat(bid.getTeam().getId()).isEqualTo(team.getId());
            assertThat(bid.getPlayer().getId()).isEqualTo(player.getId());
            assertThat(bid.getConfig().getId()).isEqualTo(config.getId());
            assertThat(bid.getBidByUser().getId()).isEqualTo(bidder.getId());
        });
    }
}
