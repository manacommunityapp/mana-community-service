package com.manacommunity.api.sports;

import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;
import com.manacommunity.api.sports.util.AuctionPlayerFlat;
import com.manacommunity.api.sports.util.AuctionPlayerPhoto;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The picture is read from the player's lazily loaded user. Inside the service's transaction
 * the user loads on demand, so the live player gets a picture; once the transaction has closed
 * (sold, pass, withdraw, add player) the same read must not fail.
 */
@DisplayName("Auction player picture with a lazily loaded user")
class SportsAuctionPlayerPhotoRepositoryTest extends BaseRepositoryTest {

    private static final String PHOTO = "https://cdn.example/mahesh.jpg";

    @Autowired private SportsMetaRepository sportMetaRepo;
    @Autowired private SportsAuctionConfigRepository configRepo;
    @Autowired private SportsAuctionPlayerRepository playerRepo;
    @Autowired private TestEntityManager em;

    private Long configId;

    @BeforeEach
    void savedSellingPlayer() {
        var community = em.persistAndFlush(TestDataBuilder.community(null, "INVITE123"));
        AppUser user = TestDataBuilder.adminUser();
        user.setId(null);
        user.setCommunity(community);
        user.setFullName("Mahesh Reddy");
        user.setProfilePicUrl(PHOTO);
        user.setBlock("B");
        user.setFlatNo("1008");
        user = em.persistAndFlush(user);

        SportsMeta sport = sportMetaRepo.save(SportsMeta.builder().name("Volleyball").build());
        SportsAuctionConfig config = configRepo.save(SportsAuctionConfig.builder()
                .sport(sport)
                .seasonName("Season 1")
                .auctionFormat(SportsAuctionConfig.AuctionFormat.OPEN_AUCTION)
                .totalTeams(4).totalPlayers(20).budgetPerTeam(100000L)
                .basePrice(1000).bidIncrementDefault(500).bidIncrementThreshold(10000L).bidIncrementAbove(1000)
                .bidTimerSeconds(30).rtmEnabled(false)
                .unsoldRule(SportsAuctionConfig.UnsoldRule.ROTATION_AUCTION)
                .status(SportsAuctionConfig.AuctionStatus.LIVE)
                .build());
        configId = config.getId();

        playerRepo.save(SportsAuctionPlayer.builder()
                .config(config)
                .user(user)
                .playerName("Mahesh Reddy")
                .category("Open")
                .playerRole("Setter")
                .age(28)
                .basePrice(1000)
                .statsJson("{}")
                .queueOrder(1)
                .status(SportsAuctionPlayer.PlayerStatus.SELLING)
                .uploadedAt(LocalDateTime.now())
                .build());
        em.flush();
        em.clear();
    }

    @Test
    @DisplayName("inside a transaction the live player's user loads on demand and the picture is sent")
    void liveStageGetsThePicture() {
        SportsAuctionPlayer selling = playerRepo.findSellingPlayer(configId).orElseThrow();

        assertThat(Hibernate.isInitialized(selling.getUser())).as("lazy proxy, not yet loaded").isFalse();
        assertThat(AuctionPlayerPhoto.urlFor(selling.getUser(), selling.getPlayerName())).isEqualTo(PHOTO);
    }

    @Test
    @DisplayName("inside a transaction the live player's flat is sent too")
    void liveStageGetsTheFlat() {
        SportsAuctionPlayer selling = playerRepo.findSellingPlayer(configId).orElseThrow();

        assertThat(AuctionPlayerFlat.labelFor(selling.getUser())).isEqualTo("Block B, Flat 1008");
    }

    @Test
    @DisplayName("after the session is gone the picture is simply left out")
    void closedSessionHasNoPictureAndDoesNotFail() {
        SportsAuctionPlayer selling = playerRepo.findSellingPlayer(configId).orElseThrow();
        em.clear(); // what happens when the service's transaction has closed

        assertThat(AuctionPlayerPhoto.urlFor(selling.getUser(), selling.getPlayerName())).isNull();
        assertThat(AuctionPlayerFlat.labelFor(selling.getUser())).isNull();
    }

    @Test
    @DisplayName("the player list loads the user with the players, so the pool gets the picture")
    void playerListGetsThePicture() {
        SportsAuctionPlayer fromList = playerRepo.findByConfigId(configId).get(0);
        em.clear();

        assertThat(AuctionPlayerPhoto.urlFor(fromList.getUser(), fromList.getPlayerName())).isEqualTo(PHOTO);
        assertThat(AuctionPlayerFlat.labelFor(fromList.getUser())).isEqualTo("Block B, Flat 1008");
    }
}
