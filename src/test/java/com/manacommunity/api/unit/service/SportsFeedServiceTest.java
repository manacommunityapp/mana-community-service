package com.manacommunity.api.unit.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.dto.SportsFeedMatchResponse;
import com.manacommunity.api.sports.dto.SportsMatchResponse;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsTournamentConfigRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.sports.scheduler.SportsTournamentSchedulerService;
import com.manacommunity.api.sports.service.SportsFeedService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService.ResolvedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SportsFeedServiceTest {

    @Mock
    private SportsTournamentMatchRepository matchRepo;
    @Mock
    private SportsTournamentConfigRepository configRepo;
    @Mock
    private SportsTournamentRepository tournamentRepo;
    @Mock
    private SportsEventRepository eventRepo;
    @Mock
    private SportsTournamentSchedulerService schedulerService;
    @Mock
    private com.manacommunity.api.repository.PostRepository postRepo;

    @InjectMocks
    private SportsFeedService feedService;

    private Community testCommunity;
    private AppUser adminUser;
    private ResolvedUser adminCtx;

    @BeforeEach
    void setUp() {
        testCommunity = new Community();
        testCommunity.setId(10L);
        testCommunity.setName("LE Paradise");

        adminUser = new AppUser();
        adminUser.setId(99L);
        adminUser.setCommunity(testCommunity);

        adminCtx = new ResolvedUser(adminUser, false, 10L);
    }

    @Test
    void testSetEventFlag_cascadesToMatchesAndSetsEventShowInFeed() {
        SportsEvent event = SportsEvent.builder()
                .name("Cricket Men")
                .community(testCommunity)
                .build();
        event.setId(1134L);

        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(200L)
                .event(event)
                .community(testCommunity)
                .build();

        SportsTournamentMatch match1 = SportsTournamentMatch.builder()
                .id(501L)
                .config(config)
                .status(MatchStatus.LIVE)
                .showInFeed(null)
                .build();

        when(eventRepo.findById(1134L)).thenReturn(Optional.of(event));
        when(configRepo.findByEventId(1134L)).thenReturn(List.of(config));
        when(matchRepo.findByConfigId(200L)).thenReturn(List.of(match1));

        feedService.setEventFlag(1134L, true, true, adminCtx);

        assertThat(event.getShowInFeed()).isTrue();
        assertThat(match1.getShowInFeed()).isTrue();
        verify(eventRepo).save(event);
        verify(matchRepo).saveAll(List.of(match1));
    }

    @Test
    void testGetEventFlag_returnsCurrentEventShowInFeed() {
        SportsEvent event = SportsEvent.builder()
                .name("Cricket Men")
                .community(testCommunity)
                .showInFeed(true)
                .build();
        event.setId(1134L);

        when(eventRepo.findById(1134L)).thenReturn(Optional.of(event));

        Boolean flag = feedService.getEventFlag(1134L);
        assertThat(flag).isTrue();
    }

    @Test
    void testGetLiveFeed_returnsCandidatesAndNormalizesStatus() {
        SportsMeta cricket = new SportsMeta();
        cricket.setName("Cricket");

        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(200L)
                .tournamentName("LEPL 2026")
                .sport(cricket)
                .community(testCommunity)
                .status(SportsTournamentConfig.TournamentStatus.ACTIVE)
                .build();

        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(777L)
                .config(config)
                .status(MatchStatus.LIVE)
                .scheduledAt(LocalDateTime.now())
                .showInFeed(true)
                .build();

        when(matchRepo.findFeedCandidatesByCommunityId(eq(10L), any(LocalDateTime.class)))
                .thenReturn(List.of(match));

        SportsMatchResponse mockMatchResponse = new SportsMatchResponse(
                777L, "LEAGUE_MATCH #3", 3, 0,
                1L, "Breeze Blasters", 2L, "Imperial Strikers",
                "#333", "#555", LocalDateTime.now().toString(),
                1L, "LE Box Cricket", null, null,
                "LIVE", "52/2 (5.3 ov)", "Pending", null, null, false, "Tower A", "Tower B"
        );
        when(schedulerService.toMatchResponse(match)).thenReturn(mockMatchResponse);

        List<SportsFeedMatchResponse> result = feedService.getLiveFeed(10L, adminCtx);

        assertThat(result).hasSize(1);
        SportsFeedMatchResponse feedMatch = result.get(0);
        assertThat(feedMatch.matchId()).isEqualTo(777L);
        assertThat(feedMatch.teamAId()).isEqualTo(1L);
        assertThat(feedMatch.teamBId()).isEqualTo(2L);
        assertThat(feedMatch.teamAName()).isEqualTo("Breeze Blasters");
        assertThat(feedMatch.status()).isEqualTo("LIVE");
    }

    @Test
    void testIsShownInFeed_guardsDraftMatchesAndConfigs() {
        SportsTournamentConfig draftConfig = SportsTournamentConfig.builder()
                .id(201L)
                .status(SportsTournamentConfig.TournamentStatus.DRAFT)
                .build();

        SportsTournamentMatch matchInDraft = SportsTournamentMatch.builder()
                .id(888L)
                .config(draftConfig)
                .status(MatchStatus.LIVE)
                .showInFeed(true)
                .build();

        assertThat(feedService.isShownInFeed(matchInDraft)).isFalse();
    }

    @Test
    void testShouldPublishResultPost_finalsOnlySkipsRoundOf16() {
        SportsEvent event = SportsEvent.builder()
                .name("Badminton")
                .feedPostPolicy(com.manacommunity.api.sports.model.FeedPostPolicy.FINALS_ONLY)
                .build();
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(200L)
                .event(event)
                .status(SportsTournamentConfig.TournamentStatus.ACTIVE)
                .build();

        SportsTournamentMatch r16Match = SportsTournamentMatch.builder()
                .id(901L)
                .config(config)
                .status(MatchStatus.COMPLETED)
                .round(MatchRound.ROUND_OF_16)
                .build();

        assertThat(feedService.shouldPublishResultPost(r16Match)).isFalse();
    }

    @Test
    void testShouldPublishResultPost_finalsOnlyPublishesFinal() {
        SportsEvent event = SportsEvent.builder()
                .name("Badminton")
                .feedPostPolicy(com.manacommunity.api.sports.model.FeedPostPolicy.FINALS_ONLY)
                .build();
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(200L)
                .event(event)
                .status(SportsTournamentConfig.TournamentStatus.ACTIVE)
                .build();

        SportsTournamentMatch finalMatch = SportsTournamentMatch.builder()
                .id(902L)
                .config(config)
                .status(MatchStatus.COMPLETED)
                .round(MatchRound.FINAL)
                .build();

        assertThat(feedService.shouldPublishResultPost(finalMatch)).isTrue();
    }

    @Test
    void testShouldPublishResultPost_knockoutsOnlyPublishesQuarterFinal() {
        SportsEvent event = SportsEvent.builder()
                .name("Cricket")
                .feedPostPolicy(com.manacommunity.api.sports.model.FeedPostPolicy.KNOCKOUTS_ONLY)
                .build();
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(200L)
                .event(event)
                .status(SportsTournamentConfig.TournamentStatus.ACTIVE)
                .build();

        SportsTournamentMatch qfMatch = SportsTournamentMatch.builder()
                .id(903L)
                .config(config)
                .status(MatchStatus.COMPLETED)
                .round(MatchRound.QUARTER_FINAL)
                .build();

        assertThat(feedService.shouldPublishResultPost(qfMatch)).isTrue();
    }

    @Test
    void testShouldPublishResultPost_explicitMatchOverrideTakesPrecedence() {
        SportsEvent event = SportsEvent.builder()
                .name("Cricket")
                .feedPostPolicy(com.manacommunity.api.sports.model.FeedPostPolicy.NONE)
                .build();
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(200L)
                .event(event)
                .status(SportsTournamentConfig.TournamentStatus.ACTIVE)
                .build();

        // Even if policy is NONE, postToFeed=true forces publish
        SportsTournamentMatch forcedMatch = SportsTournamentMatch.builder()
                .id(904L)
                .config(config)
                .status(MatchStatus.COMPLETED)
                .round(MatchRound.GROUP_STAGE)
                .postToFeed(true)
                .build();

        assertThat(feedService.shouldPublishResultPost(forcedMatch)).isTrue();

        // If postToFeed=false, forces skip even on final
        SportsTournamentMatch suppressedFinal = SportsTournamentMatch.builder()
                .id(905L)
                .config(config)
                .status(MatchStatus.COMPLETED)
                .round(MatchRound.FINAL)
                .postToFeed(false)
                .build();

        assertThat(feedService.shouldPublishResultPost(suppressedFinal)).isFalse();
    }

    @Test
    void testGetDashboardMatches_ordersFromGroupStageToFinal() {
        SportsEvent event = SportsEvent.builder()
                .id(41L)
                .name("Badminton — Mens")
                .community(testCommunity)
                .showInFeed(true)
                .build();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder()
                .id(55L)
                .event(event)
                .sport(SportsMeta.builder().id(3L).name("Badminton").build())
                .status(SportsTournamentConfig.TournamentStatus.ACTIVE)
                .build();

        LocalDateTime base = LocalDateTime.of(2026, 12, 20, 10, 0);
        SportsTournamentMatch finalMatch = SportsTournamentMatch.builder()
                .id(4L).config(cfg).round(MatchRound.FINAL).matchNumber(15)
                .status(MatchStatus.LIVE).scheduledAt(base.plusHours(3)).build();
        SportsTournamentMatch qfMatch = SportsTournamentMatch.builder()
                .id(2L).config(cfg).round(MatchRound.QUARTER_FINAL).matchNumber(9)
                .status(MatchStatus.LIVE).scheduledAt(base.plusHours(1)).build();
        SportsTournamentMatch groupMatch = SportsTournamentMatch.builder()
                .id(1L).config(cfg).round(MatchRound.GROUP_STAGE).matchNumber(1)
                .status(MatchStatus.LIVE).scheduledAt(base).build();
        SportsTournamentMatch sfMatch = SportsTournamentMatch.builder()
                .id(3L).config(cfg).round(MatchRound.SEMI_FINAL).matchNumber(13)
                .status(MatchStatus.LIVE).scheduledAt(base.plusHours(2)).build();

        when(matchRepo.findLiveFeedMatchesByCommunityId(eq(10L), any()))
                .thenReturn(List.of(finalMatch, qfMatch, groupMatch, sfMatch));
        when(matchRepo.findUpcomingCandidatesByCommunityId(eq(10L), any(), any()))
                .thenReturn(List.of());
        when(matchRepo.findRecentCompletedByCommunityId(eq(10L), any()))
                .thenReturn(List.of());
        when(schedulerService.toMatchResponse(any())).thenAnswer(inv -> {
            SportsTournamentMatch m = inv.getArgument(0);
            return new SportsMatchResponse(
                    m.getId(),
                    m.getRound().name(),
                    m.getMatchNumber(),
                    0,
                    1L, "Team A",
                    2L, "Team B",
                    null, null,
                    m.getScheduledAt().toString(),
                    null, null, null, null,
                    m.getStatus().name(),
                    null, null, null, null,
                    false, null, null, null, null, null, null
            );
        });

        List<SportsFeedMatchResponse> stripMatches = feedService.getDashboardMatches("STRIP", 10, 10L);
        assertThat(stripMatches)
                .extracting(SportsFeedMatchResponse::roundName)
                .containsExactly("GROUP_STAGE", "QUARTER_FINAL", "SEMI_FINAL");

        List<SportsFeedMatchResponse> fullMatches = feedService.getDashboardMatches("MATCHES", 10, 10L);
        assertThat(fullMatches)
                .extracting(SportsFeedMatchResponse::roundName)
                .containsExactly("GROUP_STAGE", "QUARTER_FINAL", "SEMI_FINAL", "FINAL");
    }

    @Test
    void testPublishMatchResultPost_updatesExistingPostWhenAlreadyPublished() {
        SportsTournamentConfig cfg = SportsTournamentConfig.builder()
                .id(77L)
                .createdBy(adminUser)
                .community(testCommunity)
                .build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(901L)
                .config(cfg)
                .status(MatchStatus.COMPLETED)
                .feedResultPostId(555L)
                .matchSummary("Royals chased 96 in 9.4 overs")
                .build();
        com.manacommunity.api.model.Post existingPost = com.manacommunity.api.model.Post.builder()
                .id(555L)
                .title("Old title")
                .content("Old stale score")
                .build();

        SportsMatchResponse r = new SportsMatchResponse(
                901L, "FINAL", 15, 0,
                1L, "Titans", 2L, "Royals",
                "#111", "#222", "2026-12-21T18:00:00",
                null, null, null, null,
                "COMPLETED", "95/4 (10.0 ov)", "96/3 (9.4 ov)", "Royals", null,
                false, null, null, null, null, null, null
        );
        when(matchRepo.findById(901L)).thenReturn(Optional.of(match));
        when(postRepo.findById(555L)).thenReturn(Optional.of(existingPost));
        when(schedulerService.toMatchResponse(match)).thenReturn(r);
        when(postRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Long postId = feedService.publishMatchResultPost(901L, adminCtx);

        assertThat(postId).isEqualTo(555L);
        assertThat(existingPost.getContent()).contains("Titans 95/4 (10.0 ov)").contains("Royals 96/3 (9.4 ov)").contains("Winner: Royals");
        verify(postRepo).save(existingPost);
    }
}
