package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.exception.GlobalExceptionHandler;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.sports.dto.SportsMatchResultRequest;
import com.manacommunity.api.sports.engine.BadmintonScoringEngine;
import com.manacommunity.api.sports.engine.DefaultScoringEngine;
import com.manacommunity.api.sports.engine.ScoringEngineRegistry;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.service.SportsAuctionWebSocketService;
import com.manacommunity.api.sports.service.SportsLiveScoreCacheService;
import com.manacommunity.api.sports.service.SportsMatchEventOutboxRelay;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import com.manacommunity.api.sports.service.impl.SportsAuctionServiceImpl;
import com.manacommunity.api.sports.util.CricketOversUtils;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.platform.websocket.SportsMatchRedisPublisher;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Sports Engine Review Hardening Verification Tests")
class SportsEngineHardeningTest {

    @Mock private SportsMatchEventOutboxRepository outboxRepository;
    @Mock private StringRedisTemplate redisTemplate;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private SportsTournamentMatchRepository matchRepo;
    @Mock private SportsScoringAuthorizationService scoringAuthService;
    @Mock private SportsTournamentStageRepository stageRepo;
    @Mock private SportsScheduleVersionRepository versionRepo;
    @Mock private SportsMatchPostponementRepository postponementRepo;
    @Mock private SportsTournamentReserveDayRepository reserveDayRepo;
    @Mock private SportsTournamentConfigRepository configRepo;
    @Mock private SportsBracketGenerator bracketGenerator;
    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsAuctionConfigRepository auctionConfigRepo;
    @Mock private SportsMatchPersistenceService matchPersistence;
    @Mock private SportsAuctionPlayerRepository playerRepo;
    @Mock private SportsGroupTeamStandingRepository standingRepo;
    @Mock private SportsTournamentGroupRepository groupRepo;
    @Mock private SportsSeedingService seedingService;
    @Mock private SportsTimeSlotAllocator timeSlotAllocator;
    @Mock private SportsCourtAllocator courtAllocator;
    @Mock private AuditService auditService;
    @Mock private SportsTournamentRepository tournamentRepo;
    @Mock private SportsAuctionBidRepository bidRepo;
    @Mock private SportsAuctionSessionLogRepository sessionLogRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private SportsEventRegistrationRepository regRepo;
    @Mock private SportsEventRepository eventRepo;
    @Mock private SportsMetaRepository metaRepo;
    @Mock private SportsAuctionConfigCategoryRepository catRepo;
    @Mock private SportsAuctionDisputeCommitteeRepository disputeRepo;
    @Mock private SportsAuctionWebSocketService auctionWs;
    @Mock private NotificationManagementService notificationService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Outbox stays PENDING on write and marks FAILED for retry when Redis fails")
    void outboxPendingAndRetryLifecycle() {
        SportsLiveScoreCacheService cacheService =
                new SportsLiveScoreCacheService(null, outboxRepository, objectMapper);
        SportsMatchRedisPublisher publisher =
                new SportsMatchRedisPublisher(redisTemplate, messagingTemplate, objectMapper);
        SportsMatchEventOutboxRelay relay =
                new SportsMatchEventOutboxRelay(cacheService, outboxRepository, publisher);

        when(outboxRepository.save(any(SportsMatchEventOutbox.class)))
                .thenAnswer(inv -> {
                    SportsMatchEventOutbox o = inv.getArgument(0);
                    if (o.getId() == null) o.setId(901L);
                    return o;
                });

        SportsMatchEventOutbox queued = cacheService.enqueuePendingOutbox(55L, 1L, "BALL_SCORED", java.util.Map.of("runs", 4));
        assertThat(queued.getStatus()).isEqualTo("PENDING");
        assertThat(queued.getPublishedAt()).isNull();

        when(outboxRepository.findById(901L)).thenReturn(Optional.of(queued));
        doThrow(new RuntimeException("Redis connection refused"))
                .when(redisTemplate).convertAndSend(anyString(), anyString());

        boolean delivered = relay.deliverOutboxEntry(901L);
        assertThat(delivered).isFalse();
        assertThat(queued.getStatus()).isEqualTo("FAILED");
        assertThat(queued.getRetryCount()).isEqualTo(1);
        assertThat(queued.getErrorMessage()).contains("Redis connection refused");

        reset(redisTemplate);
        boolean retried = relay.deliverOutboxEntry(901L);
        assertThat(retried).isTrue();
        assertThat(queued.getStatus()).isEqualTo("PUBLISHED");
        assertThat(queued.getPublishedAt()).isNotNull();
    }

    @Test
    @DisplayName("Scorer lease & fencing token reject rival scorer and stale match version")
    void scorerLeaseAndVersionConflicts() {
        SportsScorerConcurrencySupport support = new SportsScorerConcurrencySupport(matchRepo, scoringAuthService);
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(77L)
                .version(3L)
                .scorerFencingToken(0L)
                .status(MatchStatus.LIVE)
                .build();
        when(matchRepo.findByIdForUpdate(77L)).thenReturn(Optional.of(match));
        when(matchRepo.save(any(SportsTournamentMatch.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsScorerConcurrencySupport.ScorerLeaseResponse lease = support.claimLease(77L, 1001L, false, 5);
        assertThat(lease.fencingToken()).isEqualTo(1L);

        // Rival scorer cannot write or claim without explicit takeover while lease is active
        assertThatThrownBy(() -> support.validateVersionAndLease(match, 2002L, 3L, 1L))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> support.claimLease(77L, 2002L, false, 5))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Explicit takeover bumps fencing token to 2; old token 1 is now stale
        SportsScorerConcurrencySupport.ScorerLeaseResponse takeover = support.claimLease(77L, 2002L, true, 5);
        assertThat(takeover.fencingToken()).isEqualTo(2L);
        assertThatThrownBy(() -> support.validateVersionAndLease(match, 2002L, 3L, 1L))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Stale expectedVersion also rejected
        assertThatThrownBy(() -> support.validateVersionAndLease(match, 2002L, 2L, 2L))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Missing fencing token or unleased writes must also be rejected strictly
        assertThatThrownBy(() -> support.validateVersionAndLease(match, 2002L, 3L, null))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> support.validateVersionAndLease(match, null, 3L, 2L))
                .isInstanceOf(OptimisticLockingFailureException.class);

        SportsTournamentMatch unleasedMatch = SportsTournamentMatch.builder()
                .id(78L)
                .version(1L)
                .scorerFencingToken(0L)
                .status(MatchStatus.LIVE)
                .build();
        assertThatThrownBy(() -> support.validateVersionAndLease(unleasedMatch, 1001L, 1L, null))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Releasing lease invalidates subsequent heartbeats until re-claimed
        support.releaseLease(77L, 2002L, 2L);
        assertThatThrownBy(() -> support.heartbeatLease(77L, 2002L, 2L, 5))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> support.validateVersionAndLease(match, 2002L, 3L, 2L))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    @DisplayName("Undo and period completion enforce active scorer lease and fencing token")
    void undoAndPeriodMutationsEnforceLease() {
        SportsScorerConcurrencySupport support = new SportsScorerConcurrencySupport(matchRepo, scoringAuthService);
        SportsMatchBallEventRepository ballRepo = mock(SportsMatchBallEventRepository.class);
        SportsScoringCommandRepository commandRepo = mock(SportsScoringCommandRepository.class);
        SportsScoringCorrectionRepository correctionRepo = mock(SportsScoringCorrectionRepository.class);
        SportsScoringConfigRepository scoringConfigRepo = mock(SportsScoringConfigRepository.class);
        SportsTournamentResultNotifier resultNotifier = mock(SportsTournamentResultNotifier.class);
        SportsMatchEventOutboxRelay outboxRelay = mock(SportsMatchEventOutboxRelay.class);
        SportsMatchEventRepository matchEventRepo = mock(SportsMatchEventRepository.class);
        SportsMatchPeriodScoreRepository periodScoreRepo = mock(SportsMatchPeriodScoreRepository.class);
        SportsPlayerMatchStatsRepository playerStatsRepo = mock(SportsPlayerMatchStatsRepository.class);

        SportsLiveScoringService liveService = new SportsLiveScoringService(
                ballRepo, matchRepo, playerRepo, commandRepo, correctionRepo, scoringAuthService,
                scoringConfigRepo, resultNotifier, new ObjectMapper(), support, outboxRelay,
                mock(com.manacommunity.api.sports.scheduler.SportsMatchResultService.class)
        );
        SportsGenericScoringService genericService = new SportsGenericScoringService(
                matchEventRepo, periodScoreRepo, playerStatsRepo, scoringConfigRepo, matchRepo, teamRepo,
                playerRepo, commandRepo, correctionRepo, scoringAuthService,
                new ScoringEngineRegistry(List.of(new BadmintonScoringEngine()), new DefaultScoringEngine()),
                bracketGenerator, resultNotifier, new ObjectMapper(), support, outboxRelay
        );

        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(1L).teamName("A").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(2L).teamName("B").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(88L).version(4L).teamA(teamA).teamB(teamB).status(MatchStatus.LIVE).scorerFencingToken(0L).build();
        when(matchRepo.findByIdForUpdate(88L)).thenReturn(Optional.of(match));
        when(matchRepo.saveAndFlush(any(SportsTournamentMatch.class))).thenAnswer(inv -> inv.getArgument(0));

        // Unleased calls to undo/completePeriod are rejected before mutating events or periods
        assertThatThrownBy(() -> liveService.undoLastBall(88L, 1, 1001L, 4L, null))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> genericService.undoLastEvent(88L, 1001L, 4L, null))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> genericService.completePeriod(88L, 1, 1001L, 4L, null))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Claim lease as scorer 1001; rival 2002 with stale/valid token is rejected
        support.claimLease(88L, 1001L, false, 5);
        assertThatThrownBy(() -> liveService.undoLastBall(88L, 1, 2002L, 4L, 1L))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> genericService.completePeriod(88L, 1, 2002L, 4L, 1L))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    @DisplayName("Strict sport engine lookup refuses unknown sports")
    void strictSportEngineLookup() {
        ScoringEngineRegistry registry = new ScoringEngineRegistry(
                List.of(new BadmintonScoringEngine()), new DefaultScoringEngine());
        assertThat(registry.getRequiredEngine("BADMINTON")).isInstanceOf(BadmintonScoringEngine.class);
        assertThat(registry.getRequiredEngine("VOLLEYBALL")).isInstanceOf(DefaultScoringEngine.class);
        assertThat(registry.getRequiredEngine("Cricket (Tennis Ball)")).isInstanceOf(DefaultScoringEngine.class);
        assertThat(registry.getRequiredEngine("CRICKET_(TENNIS_BALL)")).isInstanceOf(DefaultScoringEngine.class);
        assertThat(registry.getRequiredEngine("CRICKET")).isInstanceOf(DefaultScoringEngine.class);
        assertThatThrownBy(() -> registry.getRequiredEngine("CALVINBALL"))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> registry.getRequiredEngine(null))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("Cricket 6-ball overs conversion and NRR handle .5 balls accurately")
    void cricketSixBallOversAndNrr() {
        assertThat(CricketOversUtils.oversNotationToBalls("19.5")).isEqualTo(119);
        assertThat(CricketOversUtils.ballsToOversNotation(
                CricketOversUtils.bigDecimalNotationToBalls(new BigDecimal("1.5"))
                        + CricketOversUtils.bigDecimalNotationToBalls(new BigDecimal("1.5"))))
                .isEqualTo("3.4");
        assertThatThrownBy(() -> CricketOversUtils.oversNotationToBalls("19.6"))
                .isInstanceOf(InvalidInputException.class);

        SportsBracketGenerator gen = new SportsBracketGenerator(
                configRepo, groupRepo, matchRepo, standingRepo, teamRepo,
                seedingService, timeSlotAllocator, courtAllocator, auditService, tournamentRepo);

        SportsTournamentConfig cfg = SportsTournamentConfig.builder()
                .id(1L).tournamentType(TournamentType.ROUND_ROBIN).pointsForWin(2).pointsForLoss(0).pointsForDraw(1)
                .build();
        SportsTournamentGroup grp = SportsTournamentGroup.builder().id(5L).config(cfg).groupName("Group A").build();
        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(11L).teamName("Alpha").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(12L).teamName("Bravo").build();
        SportsTournamentMatch m = SportsTournamentMatch.builder()
                .id(99L).config(cfg).group(grp).teamA(teamA).teamB(teamB)
                .round(MatchRound.GROUP_STAGE).status(MatchStatus.LIVE).build();
        SportsGroupTeamStanding stA = SportsGroupTeamStanding.builder().group(grp).team(teamA).build();
        SportsGroupTeamStanding stB = SportsGroupTeamStanding.builder().group(grp).team(teamB).build();

        when(matchRepo.findById(99L)).thenReturn(Optional.of(m));
        when(teamRepo.findById(11L)).thenReturn(Optional.of(teamA));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(standingRepo.findByGroupIdAndTeamId(5L, 11L)).thenReturn(stA);
        when(standingRepo.findByGroupIdAndTeamId(5L, 12L)).thenReturn(stB);

        gen.applyResult(new SportsMatchResultRequest(
                99L, 11L, "142/5 (19.5 ov)", "140/8 (20.0 ov)", "Won by 5 wickets",
                142, 140, 19, 20, "Alpha", "A", null, null, "19.5", "20.0"));

        // 142 / (119/6) - 140 / 20 = 7.15966... - 7.0 = +0.160 (base-10 19.5 would give +0.282!)
        assertThat(stA.getBallsFor()).isEqualTo(119);
        assertThat(stA.getNetRunRate()).isEqualTo(0.16);
    }

    @Test
    @DisplayName("Scheduler detects rostered player conflicts and blocks un-audited critical reschedules")
    void rosterConflictDetectionAndUnifiedReschedule() {
        TournamentStageService stageService = new TournamentStageService(
                stageRepo, versionRepo, postponementRepo, reserveDayRepo, configRepo,
                matchRepo, bracketGenerator, teamRepo, auctionConfigRepo, matchPersistence, playerRepo);

        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(1L).breakBetweenMatchesMinutes(15).build();
        SportsAuctionTeam tA = SportsAuctionTeam.builder().id(1L).teamName("Tigers").build();
        SportsAuctionTeam tB = SportsAuctionTeam.builder().id(2L).teamName("Lions").build();
        SportsAuctionTeam tC = SportsAuctionTeam.builder().id(3L).teamName("Eagles").build();
        SportsAuctionTeam tD = SportsAuctionTeam.builder().id(4L).teamName("Hawks").build();

        LocalDateTime slot = LocalDateTime.of(2026, 12, 1, 10, 0);
        SportsTournamentMatch m1 = SportsTournamentMatch.builder()
                .id(101L).config(cfg).matchNumber(1).round(MatchRound.GROUP_STAGE)
                .teamA(tA).teamB(tB).durationMinutes(60).status(MatchStatus.SCHEDULED).build();
        SportsTournamentMatch m2 = SportsTournamentMatch.builder()
                .id(102L).config(cfg).matchNumber(2).round(MatchRound.GROUP_STAGE)
                .teamA(tC).teamB(tD).scheduledAt(slot).durationMinutes(60).status(MatchStatus.SCHEDULED).build();

        AppUser sharedUser = new AppUser();
        sharedUser.setId(9001L);
        when(playerRepo.findByAssignedTeamIdIn(anyCollection())).thenReturn(List.of(
                SportsAuctionPlayer.builder().id(51L).user(sharedUser).assignedTeam(tA).build(),
                SportsAuctionPlayer.builder().id(52L).user(sharedUser).assignedTeam(tC).build()
        ));

        when(matchRepo.findById(101L)).thenReturn(Optional.of(m1));
        when(matchRepo.findByConfigId(1L)).thenReturn(List.of(m1, m2));

        assertThatThrownBy(() -> stageService.rescheduleMatchTransactional(
                101L, slot, null, null, "Move to 10am", "admin"))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("rostered player(s)");

        // Moving cleanly to non-overlapping 12:00 creates postponement + schedule version
        when(versionRepo.findMaxVersionNumber(1L)).thenReturn(2);
        when(versionRepo.save(any())).thenAnswer(inv -> {
            SportsScheduleVersion v = inv.getArgument(0);
            v.setId(300L);
            return v;
        });
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SportsTournamentMatch updated = stageService.rescheduleMatchTransactional(
                101L, slot.plusHours(2), null, null, "Moved after gap", "admin");
        assertThat(updated.getScheduleVersionId()).isEqualTo(300L);
        verify(postponementRepo).save(any(SportsMatchPostponement.class));
        verify(versionRepo).save(any(SportsScheduleVersion.class));
    }

    @Test
    @DisplayName("Auction placeBid reserves team budget and prevents overspending across lots")
    void auctionBudgetReservation() {
        SportsAuctionServiceImpl service = new SportsAuctionServiceImpl(
                auctionConfigRepo, playerRepo, bidRepo, teamRepo, sessionLogRepo,
                metaRepo, userRepo, catRepo, disputeRepo, regRepo, eventRepo,
                auditService, new SimpleMeterRegistry(), notificationService, auctionWs);

        SportsAuctionConfig cfg = SportsAuctionConfig.builder()
                .id(1L).status(SportsAuctionConfig.AuctionStatus.LIVE)
                .basePrice(1000).bidIncrementDefault(500).bidIncrementAbove(1000).bidIncrementThreshold(10000L)
                .build();
        SportsAuctionPlayer p1 = SportsAuctionPlayer.builder()
                .id(10L).config(cfg).playerName("Virat").basePrice(1000).status(SportsAuctionPlayer.PlayerStatus.SELLING).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder()
                .id(20L).config(cfg).teamName("Challengers").totalBudget(10000L).remainingBudget(10000L)
                .reservedBudget(6000L).spent(0L).build();
        AppUser bidder = new AppUser();
        bidder.setId(300L);

        when(auctionConfigRepo.findByIdForUpdate(1L)).thenReturn(Optional.of(cfg));
        when(playerRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(p1));
        when(teamRepo.findByIdForUpdate(20L)).thenReturn(Optional.of(team));
        when(bidRepo.findTopBidsForPlayer(10L, PageRequest.of(0, 1))).thenReturn(List.of());

        // Remaining is 10000, but 6000 is already reserved on another pending player -> 5000 exceeds available 4000
        assertThatThrownBy(() -> service.placeBid(
                new com.manacommunity.api.dto.BidRequest(1L, 10L, 20L, 5000L, false), 300L))
                .isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("Available: ₹4000");

        // 4000 fits available budget and increments reservedBudget to 10000
        when(bidRepo.findMaxBidForPlayer(10L)).thenReturn(Optional.empty());
        when(userRepo.getReferenceById(300L)).thenReturn(bidder);
        when(bidRepo.save(any())).thenAnswer(inv -> {
            SportsAuctionBid b = inv.getArgument(0);
            b.setId(77L);
            return b;
        });

        service.placeBid(new com.manacommunity.api.dto.BidRequest(1L, 10L, 20L, 4000L, false), 300L);
        assertThat(team.getReservedBudget()).isEqualTo(10000L);
    }

    @Test
    @DisplayName("Opening bid accepts player base price, rejects non-SELLING/cross-config, and RTM settles with reservation release")
    void auctionOpeningBidAndRtmSettlement() {
        SportsAuctionServiceImpl service = new SportsAuctionServiceImpl(
                auctionConfigRepo, playerRepo, bidRepo, teamRepo, sessionLogRepo,
                metaRepo, userRepo, catRepo, disputeRepo, regRepo, eventRepo,
                auditService, new SimpleMeterRegistry(), notificationService, auctionWs);

        SportsAuctionConfig cfg = SportsAuctionConfig.builder()
                .id(1L).status(SportsAuctionConfig.AuctionStatus.LIVE)
                .rtmEnabled(true)
                .basePrice(1000).bidIncrementDefault(500).bidIncrementAbove(1000).bidIncrementThreshold(10000L)
                .build();
        SportsAuctionConfig otherCfg = SportsAuctionConfig.builder().id(2L).build();

        SportsAuctionPlayer p1 = SportsAuctionPlayer.builder()
                .id(10L).config(cfg).playerName("Virat").basePrice(2500).queueOrder(1)
                .status(SportsAuctionPlayer.PlayerStatus.SELLING).build();
        SportsAuctionTeam topTeam = SportsAuctionTeam.builder()
                .id(20L).config(cfg).teamName("Challengers").totalBudget(50000L).remainingBudget(50000L)
                .reservedBudget(5000L).spent(0L).build();
        SportsAuctionTeam rtmTeam = SportsAuctionTeam.builder()
                .id(21L).config(cfg).teamName("Super Kings").totalBudget(50000L).remainingBudget(50000L)
                .reservedBudget(0L).spent(0L).build();
        SportsAuctionTeam wrongConfigTeam = SportsAuctionTeam.builder()
                .id(99L).config(otherCfg).teamName("Outsiders").totalBudget(50000L).remainingBudget(50000L)
                .reservedBudget(0L).spent(0L).build();

        AppUser admin = new AppUser();
        admin.setId(300L);

        // 1. Opening current player returns 0 currentBid and effective player basePrice (2500) as nextBid
        when(auctionConfigRepo.findById(1L)).thenReturn(Optional.of(cfg));
        when(auctionConfigRepo.findByIdForUpdate(1L)).thenReturn(Optional.of(cfg));
        when(playerRepo.findSellingPlayer(1L)).thenReturn(Optional.of(p1));
        when(bidRepo.findMaxBidForPlayer(10L)).thenReturn(Optional.empty());
        var current = service.getCurrentPlayer(1L);
        assertThat(current.currentBid()).isEqualTo(0L);
        assertThat(current.nextBid()).isEqualTo(2500L);

        // 2. Reject cross-config team
        when(playerRepo.findById(10L)).thenReturn(Optional.of(p1));
        when(playerRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(p1));
        when(bidRepo.findTopBidsForPlayer(10L, PageRequest.of(0, 1))).thenReturn(List.of());
        when(teamRepo.findByIdForUpdate(99L)).thenReturn(Optional.of(wrongConfigTeam));
        assertThatThrownBy(() -> service.placeBid(
                new com.manacommunity.api.dto.BidRequest(1L, 10L, 99L, 2500L, false), 300L))
                .isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("does not belong to auction config");

        // 3. Reject non-RTM sale to a team that is NOT the highest bidder
        SportsAuctionBid topBid = SportsAuctionBid.builder()
                .id(55L).config(cfg).player(p1).team(topTeam).bidAmount(5000L).build();
        when(bidRepo.findTopBidsForPlayer(10L, PageRequest.of(0, 1))).thenReturn(List.of(topBid));
        assertThatThrownBy(() -> service.soldPlayer(
                new com.manacommunity.api.sports.dto.SoldPlayerRequest(10L, 21L, false), 300L))
                .isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("RTM");

        // 4. RTM sale releases topTeam's reservedBudget (5000 -> 0), deducts rtmTeam, sets rtmUsed=true
        when(teamRepo.findByIdForUpdate(20L)).thenReturn(Optional.of(topTeam));
        when(teamRepo.findByIdForUpdate(21L)).thenReturn(Optional.of(rtmTeam));
        when(userRepo.getReferenceById(300L)).thenReturn(admin);
        when(playerRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(teamRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SportsAuctionPlayer sold = service.soldPlayer(
                new com.manacommunity.api.sports.dto.SoldPlayerRequest(10L, 21L, true), 300L);
        assertThat(sold.getRtmUsed()).isTrue();
        assertThat(sold.getAssignedTeam().getId()).isEqualTo(21L);
        assertThat(sold.getSoldPrice()).isEqualTo(5000L);
        assertThat(topTeam.getReservedBudget()).isEqualTo(0L);
        assertThat(rtmTeam.getRemainingBudget()).isEqualTo(45000L);
        assertThat(rtmTeam.getSpent()).isEqualTo(5000L);
    }

    @Test
    @DisplayName("Lease endpoints invalidate live cache and exception handler preserves lease conflict messages")
    void leaseMutationsInvalidateCacheAndPreserveLeaseConflictMessage() {
        SportsLiveScoringService liveService = mock(SportsLiveScoringService.class);
        SportsLiveScoreCacheService cacheService = mock(SportsLiveScoreCacheService.class);
        SportsMatchRedisPublisher redisPublisher = mock(SportsMatchRedisPublisher.class);
        SportsMatchEventOutboxRepository outboxRepo = mock(SportsMatchEventOutboxRepository.class);
        SportsScorerConcurrencySupport concurrency = mock(SportsScorerConcurrencySupport.class);

        SportsLiveScoringController controller = new SportsLiveScoringController(
                liveService, cacheService, redisPublisher, outboxRepo, concurrency, null, null);

        SportsScorerConcurrencySupport.ScorerLeaseResponse leaseResp =
                new SportsScorerConcurrencySupport.ScorerLeaseResponse(493L, 1L, 2L, 13L, "2026-12-17T10:20:00");
        when(concurrency.claimLease(493L, null, false, null)).thenReturn(leaseResp);
        when(concurrency.heartbeatLease(493L, null, 2L, null)).thenReturn(leaseResp);

        controller.claimScorerLease(493L, false, null, null);
        controller.heartbeatScorerLease(493L, 2L, null, null);
        controller.releaseScorerLease(493L, 2L, null);
        verify(cacheService, times(3)).invalidate(493L);

        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        org.springframework.mock.web.MockHttpServletRequest req =
                new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/tournament/match/493/scorer-lease/claim");

        var leaseErr = handler.handleOptimisticLock(
                new OptimisticLockingFailureException("Match scoring lease is currently held by another scorer (userId=1). Explicit takeover is required."),
                req);
        assertThat(leaseErr.getStatusCode().value()).isEqualTo(409);
        assertThat(leaseErr.getBody().getMessage()).contains("Match scoring lease is currently held by another scorer");

        var staleErr = handler.handleOptimisticLock(
                new OptimisticLockingFailureException("Stale match version: expected 11, actual 12"),
                req);
        assertThat(staleErr.getStatusCode().value()).isEqualTo(409);
        assertThat(staleErr.getBody().getMessage())
                .isEqualTo("This record was updated by someone else. Please reload and try again.");
    }

    @Test
    @DisplayName("Lease operations acquire row lock before authorization read to prevent stale Hibernate L1 version")
    void leaseOperationsLockRowBeforeAuthorizationCheck() {
        SportsScorerConcurrencySupport support = new SportsScorerConcurrencySupport(matchRepo, scoringAuthService);
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(493L)
                .version(15L)
                .scorerFencingToken(0L)
                .status(MatchStatus.LIVE)
                .build();
        when(matchRepo.findByIdForUpdate(493L)).thenReturn(Optional.of(match));
        when(matchRepo.save(any(SportsTournamentMatch.class))).thenAnswer(inv -> inv.getArgument(0));

        support.claimLease(493L, 1L, false, 5);
        support.heartbeatLease(493L, 1L, 1L, 5);
        support.releaseLease(493L, 1L, 1L);

        var order = inOrder(matchRepo, scoringAuthService);
        order.verify(matchRepo).findByIdForUpdate(493L);
        order.verify(scoringAuthService).validateScorerForMatch(493L, 1L);
        order.verify(matchRepo).findByIdForUpdate(493L);
        order.verify(scoringAuthService).validateScorerForMatch(493L, 1L);
        order.verify(matchRepo).findByIdForUpdate(493L);
        order.verify(scoringAuthService).validateScorerForMatch(493L, 1L);
    }
}
