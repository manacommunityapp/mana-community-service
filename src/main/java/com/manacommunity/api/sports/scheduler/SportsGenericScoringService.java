package com.manacommunity.api.sports.scheduler;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.engine.ScoringEngine;
import com.manacommunity.api.sports.engine.ScoringEngineRegistry;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.ResultType;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.SportsMatchEventOutboxRelay;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsGenericScoringService {

    private final SportsMatchEventRepository eventRepo;
    private final SportsMatchPeriodScoreRepository periodScoreRepo;
    private final SportsPlayerMatchStatsRepository playerStatsRepo;
    private final SportsScoringConfigRepository scoringConfigRepo;
    private final SportsTournamentMatchRepository matchRepo;
    private final SportsAuctionTeamRepository teamRepo;
    private final SportsAuctionPlayerRepository playerRepo;
    private final SportsScoringCommandRepository commandRepo;
    private final SportsScoringCorrectionRepository correctionRepo;
    private final SportsScoringAuthorizationService authService;
    private final ScoringEngineRegistry engineRegistry;
    private final SportsBracketGenerator bracketGenerator;
    private final SportsTournamentResultNotifier resultNotifier;
    private final ObjectMapper objectMapper;
    private final SportsScorerConcurrencySupport concurrencySupport;
    private final SportsMatchEventOutboxRelay outboxRelay;

    private static final Set<String> POINT_BASED_SPORTS = Set.of(
            "BADMINTON", "VOLLEYBALL", "BEACH_VOLLEYBALL", "GRASS_VOLLEYBALL", "THROWBALL",
            "TABLE_TENNIS", "TENNIS",
            "PICKLEBALL", "SQUASH", "CARROM", "FOOSBALL",
            "POOL", "BILLIARDS", "SNOOKER", "DART", "BOWLING", "TUG_OF_WAR", "CHESS"
    );

    private static final Set<String> TIMED_SPORTS = Set.of(
            "FOOTBALL", "SOCCER", "BASKETBALL", "KABADDI"
    );

    private static final Set<String> INDIVIDUAL_SPORTS = Set.of(
            "BADMINTON", "TABLE_TENNIS", "TENNIS", "PICKLEBALL",
            "SQUASH", "CARROM", "POOL", "BILLIARDS", "SNOOKER", "CHESS"
    );

    @Transactional
    public SportsGenericScoreResponse recordEvent(SportsGenericScoreRequest req, Long userId) {
        log.info("Recording generic score event matchId={} teamId={} eventType={} userId={}",
                req.matchId(), req.teamId(), req.eventType(), userId);

        // 1. Idempotency check: if commandId already exists, return snapshot
        if (req.commandId() != null) {
            Optional<SportsScoringCommand> existingCmd = commandRepo.findByCommandId(req.commandId());
            if (existingCmd.isPresent() && existingCmd.get().getResponseSnapshot() != null) {
                log.info("Idempotent hit for generic score commandId={}", req.commandId());
                try {
                    return objectMapper.readValue(existingCmd.get().getResponseSnapshot(), SportsGenericScoreResponse.class);
                } catch (JsonProcessingException e) {
                    log.warn("Failed to deserialize cached response for commandId={}", req.commandId(), e);
                }
            }
        }

        // 2. Lock match before authorization check so Hibernate L1 cache never caches a stale @Version
        SportsTournamentMatch match = concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(req.matchId())
                : matchRepo.findById(req.matchId())
                        .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", req.matchId()));

        if (userId != null) {
            authService.validateScorerForMatch(req.matchId(), userId);
        }

        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, req.expectedVersion(), req.fencingToken());
        }

        if (match.getStatus() == MatchStatus.COMPLETED) {
            throw new InvalidInputException("This match is already completed. Undo the last point to reopen it.");
        }

        ensureTeamsForMatch(match);

        // 3. Validate team membership in match
        String sportType = resolveSportType(match);
        boolean isIndiv = sportType != null && INDIVIDUAL_SPORTS.contains(sportType.toUpperCase());

        Long resolvedTeamId = resolveRequestedTeamId(match, req.teamId());
        boolean isTeamA = match.getTeamA() != null && match.getTeamA().getId().equals(resolvedTeamId);
        boolean isTeamB = match.getTeamB() != null && match.getTeamB().getId().equals(resolvedTeamId);
        if (!isTeamA && !isTeamB) {
            String label = isIndiv ? "Participant " : "Team ";
            throw new InvalidInputException(label + req.teamId() + " does not belong to match " + match.getId());
        }

        SportsAuctionTeam team = teamRepo.findById(resolvedTeamId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", resolvedTeamId));

        SportsAuctionPlayer player = req.playerId() != null
                ? playerRepo.findById(req.playerId()).orElse(null) : null;

        // 4. Sport engine specific validation
        ScoringEngine engine = engineRegistry.getRequiredEngine(sportType);
        engine.validateScoreEvent(match, req);

        if (match.getStatus() != MatchStatus.LIVE) {
            match.setStatus(MatchStatus.LIVE);
            if (match.getStartedAt() == null) match.setStartedAt(LocalDateTime.now());
            matchRepo.save(match);
        }

        SportsMatchEvent event = SportsMatchEvent.builder()
                .match(match)
                .team(team)
                .player(player)
                .commandId(req.commandId())
                .eventType(req.eventType())
                .periodNumber(req.periodNumber())
                .matchMinute(req.matchMinute())
                .pointsAwarded(req.pointsAwarded())
                .description(req.description())
                .secondaryPlayerId(req.secondaryPlayerId())
                .isUndone(false)
                .createdBy(userId)
                .build();

        eventRepo.save(event);

        if (POINT_BASED_SPORTS.contains(sportType) && req.pointsAwarded() > 0) {
            updatePeriodScore(match, req.periodNumber(), resolvedTeamId, req.pointsAwarded(), sportType);
        }

        updateMatchScore(match, sportType);
        if (POINT_BASED_SPORTS.contains(sportType) && req.pointsAwarded() > 0) {
            finishIfWonBy(match, req.periodNumber(), sportType);
        }

        SportsGenericScoreResponse response = toResponse(event);

        // Store command for idempotency
        if (req.commandId() != null) {
            String payloadJson = null;
            String responseJson = null;
            try {
                payloadJson = objectMapper.writeValueAsString(req);
                responseJson = objectMapper.writeValueAsString(response);
            } catch (JsonProcessingException ignored) {}

            SportsScoringCommand cmd = SportsScoringCommand.builder()
                    .commandId(req.commandId())
                    .match(match)
                    .sequenceNo((long) event.getId())
                    .commandType("RECORD_GENERIC_EVENT")
                    .payload(payloadJson)
                    .responseSnapshot(responseJson)
                    .appliedBy(userId)
                    .appliedAt(LocalDateTime.now())
                    .build();
            commandRepo.save(cmd);
        }

        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(match.getId(), "GENERIC_EVENT_SCORED", response);
        }

        return response;
    }

    @Transactional
    public SportsGenericScoreResponse undoLastEvent(Long matchId) {
        return undoLastEvent(matchId, null, null, null);
    }

    @Transactional
    public SportsGenericScoreResponse undoLastEvent(Long matchId,
                                                    Long userId,
                                                    Long expectedVersion,
                                                    Long fencingToken) {
        log.info("Undoing last generic score event matchId={} userId={}", matchId, userId);
        SportsTournamentMatch lockedMatch = concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(matchId)
                : null;
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null && lockedMatch != null) {
            concurrencySupport.validateVersionAndLease(lockedMatch, userId, expectedVersion, fencingToken);
        }
        SportsTournamentMatch match = lockedMatch != null ? lockedMatch
                : matchRepo.findById(matchId)
                        .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        String sportType = resolveSportType(match);

        List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(matchId);
        List<SportsMatchEvent> events = eventRepo.findByMatchIdAndIsUndoneFalseOrderByCreatedAt(matchId);

        // If the scorer stepped into an empty next set/period (0-0 with no events recorded in it),
        // undo removes that empty period so they cleanly return to the previous set.
        if (periods.size() > 1) {
            SportsMatchPeriodScore trailing = periods.get(periods.size() - 1);
            boolean trailingHasEvents = events.stream()
                    .anyMatch(e -> Objects.equals(e.getPeriodNumber(), trailing.getPeriodNumber()));
            if (trailing.getScoreTeamA() == 0 && trailing.getScoreTeamB() == 0 && !trailingHasEvents) {
                periodScoreRepo.delete(trailing);
                periodScoreRepo.flush();
                if (match.getStatus() == MatchStatus.COMPLETED) {
                    bracketGenerator.revertResult(match);
                }
                updateMatchScore(match, sportType);
                return new SportsGenericScoreResponse(
                        null, matchId, null, null, null, null,
                        "UNDO_PERIOD", trailing.getPeriodNumber() - 1, null, 0,
                        "Returned to Set " + (trailing.getPeriodNumber() - 1),
                        null, null, LocalDateTime.now().toString(),
                        match.getVersion(), match.getScorerFencingToken());
            }
        }

        if (events.isEmpty()) throw new InvalidInputException("No events to undo for this match.");

        SportsMatchEvent last = events.get(events.size() - 1);
        boolean wonOnPoints = match.getStatus() == MatchStatus.COMPLETED && isWonOnSets(match, sportType);

        last.setIsUndone(true);
        eventRepo.save(last);

        if (POINT_BASED_SPORTS.contains(sportType) && last.getPointsAwarded() > 0) {
            recalculatePeriodScore(match, last.getPeriodNumber(), sportType);
        }

        if (wonOnPoints && !isWonOnSets(match, sportType)) {
            // Refuses, and so rolls the undo back, if the winner's next match has already started.
            bracketGenerator.revertResult(match);
        }

        updateMatchScore(match, sportType);

        // Log correction audit
        correctionRepo.save(SportsScoringCorrection.builder()
                .match(match)
                .originalEventId(last.getId())
                .correctionType("UNDO_GENERIC_EVENT")
                .reason("Undid " + last.getEventType() + " event #" + last.getId())
                .correctedBy(userId != null ? userId : last.getCreatedBy())
                .createdAt(LocalDateTime.now())
                .build());

        SportsGenericScoreResponse response = toResponse(last);
        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(match.getId(), "UNDO_GENERIC_EVENT", response);
        }
        return response;
    }

    @Transactional
    public SportsGenericMatchStateResponse getMatchState(Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));

        ensureTeamsForMatch(match);

        String sportType = resolveSportType(match);
        List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(matchId);
        List<SportsMatchEvent> events = eventRepo.findByMatchIdAndIsUndoneFalseOrderByCreatedAt(matchId);

        int currentPeriod = periods.isEmpty() ? 1 : periods.get(periods.size() - 1).getPeriodNumber();
        int totalScoreA = 0;
        int totalScoreB = 0;
        int periodsWonA = 0;
        int periodsWonB = 0;

        SportsScoringConfig config = resolveConfig(match, sportType);
        ScoringEngine engine = engineRegistry.getRequiredEngine(sportType);

        List<SportsPeriodScoreResponse> periodResponses = new ArrayList<>();
        for (SportsMatchPeriodScore ps : periods) {
            periodResponses.add(new SportsPeriodScoreResponse(
                    ps.getPeriodNumber(), ps.getPeriodLabel(), ps.getScoreTeamA(), ps.getScoreTeamB()
            ));
            if (POINT_BASED_SPORTS.contains(sportType)) {
                if (engine.checkPeriodWon(match, ps, config)) {
                    if (ps.getScoreTeamA() > ps.getScoreTeamB()) periodsWonA++;
                    else if (ps.getScoreTeamB() > ps.getScoreTeamA()) periodsWonB++;
                }
                totalScoreA += ps.getScoreTeamA();
                totalScoreB += ps.getScoreTeamB();
            } else {
                totalScoreA += ps.getScoreTeamA();
                totalScoreB += ps.getScoreTeamB();
            }
        }

        if (TIMED_SPORTS.contains(sportType) && periods.isEmpty()) {
            totalScoreA = countPointsForTeam(events, match.getTeamA() != null ? match.getTeamA().getId() : null);
            totalScoreB = countPointsForTeam(events, match.getTeamB() != null ? match.getTeamB().getId() : null);
        }

        List<SportsGenericScoreResponse> recentEvents = events.stream()
                .skip(Math.max(0, events.size() - 20))
                .map(this::toResponse)
                .toList();

        SportsScoringConfigResponse configResponse = config != null ? toConfigResponse(config) : null;

        String teamAName = match.getTeamA() != null ? match.getTeamA().getTeamName() : extractCompetitorName(match, true);
        String teamBName = match.getTeamB() != null ? match.getTeamB().getTeamName() : extractCompetitorName(match, false);

        return new SportsGenericMatchStateResponse(
                matchId,
                match.getStatus().name(),
                sportType,
                match.getTeamA() != null ? match.getTeamA().getId() : null,
                teamAName,
                match.getTeamA() != null ? match.getTeamA().getColorHex() : "#6366f1",
                match.getTeamB() != null ? match.getTeamB().getId() : null,
                teamBName,
                match.getTeamB() != null ? match.getTeamB().getColorHex() : "#f97316",
                currentPeriod,
                totalScoreA,
                totalScoreB,
                periodsWonA,
                periodsWonB,
                periodResponses,
                recentEvents,
                configResponse,
                match.getVersion(),
                match.getScorerFencingToken(),
                match.getTeamA() != null ? match.getTeamA().getLogoUrl() : null,
                match.getTeamB() != null ? match.getTeamB().getLogoUrl() : null,
                match.getTossWinner() != null ? match.getTossWinner().getId() : null,
                match.getTossDecision()
        );
    }

    @Transactional
    public SportsPeriodScoreResponse recordPeriodResult(Long matchId, Integer periodNumber, Integer scoreA, Integer scoreB) {
        return recordPeriodResult(matchId, periodNumber, scoreA, scoreB, null, null, null);
    }

    @Transactional
    public SportsPeriodScoreResponse recordPeriodResult(Long matchId,
                                                        Integer periodNumber,
                                                        Integer scoreA,
                                                        Integer scoreB,
                                                        Long userId,
                                                        Long expectedVersion,
                                                        Long fencingToken) {
        log.info("Recording period result matchId={} period={} scoreA={} scoreB={} userId={}",
                matchId, periodNumber, scoreA, scoreB, userId);
        SportsTournamentMatch match = concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(matchId)
                : matchRepo.findById(matchId)
                        .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, expectedVersion, fencingToken);
        }

        ensureTeamsForMatch(match);

        String sportType = resolveSportType(match);
        String label = buildPeriodLabel(sportType, periodNumber);

        List<SportsMatchPeriodScore> existing = periodScoreRepo.findByMatchIdOrderByPeriodNumber(matchId);
        SportsMatchPeriodScore period = existing.stream()
                .filter(p -> p.getPeriodNumber().equals(periodNumber))
                .findFirst()
                .orElse(SportsMatchPeriodScore.builder()
                        .match(match)
                        .periodNumber(periodNumber)
                        .periodLabel(label)
                        .build());

        period.setScoreTeamA(scoreA);
        period.setScoreTeamB(scoreB);
        periodScoreRepo.save(period);

        syncAfterPeriodEdit(match, periodNumber, sportType);

        SportsPeriodScoreResponse response = new SportsPeriodScoreResponse(periodNumber, label, scoreA, scoreB);
        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(matchId, "PERIOD_SCORED", response);
        }
        return response;
    }

    @Transactional
    public List<SportsPeriodScoreResponse> replacePeriodScores(Long matchId, List<Map<String, Integer>> periodInputs) {
        return replacePeriodScores(matchId, periodInputs, null, null, null);
    }

    @Transactional
    public List<SportsPeriodScoreResponse> replacePeriodScores(Long matchId,
                                                               List<Map<String, Integer>> periodInputs,
                                                               Long userId,
                                                               Long expectedVersion,
                                                               Long fencingToken) {
        log.info("Replacing period scores matchId={} count={} userId={}",
                matchId, periodInputs != null ? periodInputs.size() : 0, userId);
        SportsTournamentMatch match = concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(matchId)
                : matchRepo.findById(matchId)
                        .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, expectedVersion, fencingToken, false);
        }

        ensureTeamsForMatch(match);

        String sportType = resolveSportType(match);
        List<SportsMatchPeriodScore> existing = periodScoreRepo.findByMatchIdOrderByPeriodNumber(matchId);
        Map<Integer, SportsMatchPeriodScore> existingByNum = existing.stream()
                .collect(Collectors.toMap(SportsMatchPeriodScore::getPeriodNumber, p -> p, (a, b) -> a));

        Set<Integer> keepPeriods = new HashSet<>();
        List<SportsMatchPeriodScore> savedPeriods = new ArrayList<>();
        if (periodInputs != null) {
            for (int i = 0; i < periodInputs.size(); i++) {
                Map<String, Integer> entry = periodInputs.get(i);
                if (entry == null) continue;
                int periodNumber = entry.get("periodNumber") != null ? entry.get("periodNumber") : (i + 1);
                int scoreA = entry.get("scoreA") != null ? entry.get("scoreA") : 0;
                int scoreB = entry.get("scoreB") != null ? entry.get("scoreB") : 0;
                if (periodNumber < 1 || scoreA < 0 || scoreB < 0) {
                    throw new InvalidInputException("Invalid period number or score.");
                }
                keepPeriods.add(periodNumber);
                String label = buildPeriodLabel(sportType, periodNumber);
                SportsMatchPeriodScore period = existingByNum.getOrDefault(periodNumber,
                        SportsMatchPeriodScore.builder()
                                .match(match)
                                .periodNumber(periodNumber)
                                .periodLabel(label)
                                .build());
                period.setPeriodLabel(label);
                period.setScoreTeamA(scoreA);
                period.setScoreTeamB(scoreB);
                savedPeriods.add(periodScoreRepo.save(period));
            }
        }

        List<SportsMatchPeriodScore> toRemove = existing.stream()
                .filter(p -> !keepPeriods.contains(p.getPeriodNumber()))
                .toList();
        if (!toRemove.isEmpty()) {
            periodScoreRepo.deleteAll(toRemove);
            periodScoreRepo.flush();
        }

        syncAfterPeriodEdit(match, null, sportType);
        return savedPeriods.stream()
                .sorted(Comparator.comparing(SportsMatchPeriodScore::getPeriodNumber))
                .map(p -> new SportsPeriodScoreResponse(p.getPeriodNumber(), p.getPeriodLabel(), p.getScoreTeamA(), p.getScoreTeamB()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SportsPlayerMatchStatsResponse> getPlayerMatchStats(Long matchId) {
        List<SportsPlayerMatchStats> statsList = playerStatsRepo.findByMatchId(matchId);
        return statsList.stream().map(s -> {
            Map<String, Object> statsMap = parseStatsJson(s.getStatsJson());
            return new SportsPlayerMatchStatsResponse(
                    s.getPlayer().getId(),
                    s.getPlayer().getPlayerName(),
                    s.getTeam().getTeamName(),
                    s.getSportType(),
                    statsMap
            );
        }).toList();
    }

    @Transactional
    public void completePeriod(Long matchId, Integer periodNumber) {
        completePeriod(matchId, periodNumber, null, null, null);
    }

    @Transactional
    public void completePeriod(Long matchId,
                               Integer periodNumber,
                               Long userId,
                               Long expectedVersion,
                               Long fencingToken) {
        log.info("Completing period matchId={} period={} userId={}", matchId, periodNumber, userId);
        SportsTournamentMatch match = concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(matchId)
                : matchRepo.findById(matchId)
                        .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, expectedVersion, fencingToken);
        }

        ensureTeamsForMatch(match);

        String sportType = resolveSportType(match);
        SportsScoringConfig config = resolveConfig(match, sportType);
        ScoringEngine engine = engineRegistry.getRequiredEngine(sportType);

        List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(matchId);

        if (match.getStatus() == MatchStatus.COMPLETED) return; // the winning point already finished it

        if (engine.checkMatchWon(match, periods, config)) {
            finishMatch(match, sportType, config, periods);
        } else {
            int nextPeriod = periodNumber + 1;
            String label = buildPeriodLabel(sportType, nextPeriod);
            boolean exists = periods.stream().anyMatch(p -> p.getPeriodNumber().equals(nextPeriod));
            if (!exists) {
                SportsMatchPeriodScore next = SportsMatchPeriodScore.builder()
                        .match(match)
                        .periodNumber(nextPeriod)
                        .periodLabel(label)
                        .scoreTeamA(0)
                        .scoreTeamB(0)
                        .build();
                periodScoreRepo.save(next);
            }
        }
    }

    /** True when the sport is decided by winning sets and one side has won enough of them. */
    private boolean isWonOnSets(SportsTournamentMatch match, String sportType) {
        SportsScoringConfig config = resolveConfig(match, sportType);
        if (config.getPeriodsToWin() == null) return false;
        return engineRegistry.getRequiredEngine(sportType)
                .checkMatchWon(match, periodScoreRepo.findByMatchIdOrderByPeriodNumber(match.getId()), config);
    }

    /** Reopens a completed generic match so admins or scorers can adjust points/sets cleanly. */
    @Transactional
    public SportsGenericMatchStateResponse reopenMatch(Long matchId,
                                                       Long userId,
                                                       Long expectedVersion,
                                                       Long fencingToken) {
        log.info("Reopening generic match matchId={} userId={}", matchId, userId);
        SportsTournamentMatch match = concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(matchId)
                : matchRepo.findById(matchId)
                        .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, expectedVersion, fencingToken, false);
        }
        String sportType = resolveSportType(match);
        if (match.getStatus() == MatchStatus.COMPLETED) {
            bracketGenerator.revertResult(match);
            updateMatchScore(match, sportType);
            correctionRepo.save(SportsScoringCorrection.builder()
                    .match(match)
                    .originalEventId(matchId)
                    .correctionType("REOPEN_MATCH")
                    .reason("Reopened completed match for score adjustment")
                    .correctedBy(userId)
                    .createdAt(LocalDateTime.now())
                    .build());
        } else if (match.getStatus() == MatchStatus.SCHEDULED || match.getStatus() == MatchStatus.PUBLISHED) {
            match.setStatus(MatchStatus.LIVE);
            if (match.getStartedAt() == null) {
                match.setStartedAt(LocalDateTime.now());
            }
            matchRepo.save(match);
        }
        return getMatchState(matchId);
    }

    /**
     * Synchronizes match outcome after period scores are directly edited. On an already completed
     * match this recalculates winner, group standings, and next-round slots (or reopens if unwon).
     */
    private void syncAfterPeriodEdit(SportsTournamentMatch match, Integer editedPeriodNumber, String sportType) {
        updateMatchScore(match, sportType);
        if (match.getStatus() == MatchStatus.COMPLETED) {
            SportsScoringConfig config = resolveConfig(match, sportType);
            ScoringEngine engine = engineRegistry.getRequiredEngine(sportType);
            List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(match.getId());
            boolean decided = config.getPeriodsToWin() == null || engine.checkMatchWon(match, periods, config);
            if (decided) {
                finishMatch(match, sportType, config, periods, true);
            } else {
                bracketGenerator.revertResult(match);
                updateMatchScore(match, sportType);
            }
            return;
        }
        if (editedPeriodNumber != null) {
            finishIfWonBy(match, editedPeriodNumber, sportType);
        }
    }

    /** Finishes the match if the set just scored is won and it was the deciding one. */
    private void finishIfWonBy(SportsTournamentMatch match, Integer periodNumber, String sportType) {
        if (match.getStatus() == MatchStatus.COMPLETED) return;
        SportsScoringConfig config = resolveConfig(match, sportType);
        ScoringEngine engine = engineRegistry.getRequiredEngine(sportType);
        List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(match.getId());
        boolean setWon = periods.stream()
                .filter(p -> p.getPeriodNumber().equals(periodNumber))
                .anyMatch(p -> engine.checkPeriodWon(match, p, config));
        if (setWon && engine.checkMatchWon(match, periods, config)) {
            finishMatch(match, sportType, config, periods, false);
        }
    }

    /** Declares the result, moves the winner on in the bracket and sends the result notification. */
    private void finishMatch(SportsTournamentMatch match, String sportType, SportsScoringConfig config,
                             List<SportsMatchPeriodScore> periods) {
        finishMatch(match, sportType, config, periods, false);
    }

    private void finishMatch(SportsTournamentMatch match, String sportType, SportsScoringConfig config,
                             List<SportsMatchPeriodScore> periods, boolean strictWinnerCheck) {
        ScoringEngine engine = engineRegistry.getRequiredEngine(sportType);
        int totalA = 0;
        int totalB = 0;
        for (SportsMatchPeriodScore ps : periods) {
            if (config.getPeriodsToWin() == null) {
                totalA += ps.getScoreTeamA();
                totalB += ps.getScoreTeamB();
            } else if (engine.checkPeriodWon(match, ps, config)) {
                if (ps.getScoreTeamA() > ps.getScoreTeamB()) totalA++;
                else if (ps.getScoreTeamB() > ps.getScoreTeamA()) totalB++;
            }
        }
        String side = totalA > totalB ? "A" : totalB > totalA ? "B" : null;
        SportsAuctionTeam winner = "A".equals(side) ? match.getTeamA() : "B".equals(side) ? match.getTeamB() : null;
        String winnerName = winner != null ? winner.getTeamName()
                : side == null ? null : extractCompetitorName(match, "A".equals(side));

        updateMatchScore(match, sportType);
        match.setResultType(side == null ? ResultType.DRAW : ResultType.WIN);

        // The bracket sees the match as it was before: it completes it and counts the result once.
        try {
            bracketGenerator.applyResult(new SportsMatchResultRequest(
                    match.getId(),
                    winner != null ? winner.getId() : null,
                    match.getScoreTeamA(),
                    match.getScoreTeamB(),
                    match.getMatchNotes(),
                    null, null, null, null,
                    winnerName,
                    side
            ));
        } catch (InvalidInputException ex) {
            if (strictWinnerCheck) {
                throw ex;
            }
            log.warn("Failed to advance bracket on generic match completion: {}", ex.getMessage());
        } catch (Exception ex) {
            log.warn("Failed to advance bracket on generic match completion: {}", ex.getMessage());
        }

        match.setStatus(MatchStatus.COMPLETED);
        if (match.getCompletedAt() == null) match.setCompletedAt(LocalDateTime.now());
        match.setWinner(winner);
        match.setWinnerName(winnerName);
        match.setWinnerSide(side);
        matchRepo.save(match);

        try {
            resultNotifier.notifyMatchResult(match.getId());
        } catch (Exception ex) {
            log.warn("Failed to notify generic match result: {}", ex.getMessage());
        }
    }

    @Transactional
    public SportsScoringConfigResponse saveScoringConfig(SportsScoringConfigRequest req) {
        return saveScoringConfig(req, false);
    }

    @Transactional
    public SportsScoringConfigResponse saveScoringConfig(SportsScoringConfigRequest req, boolean clearMatchOverrides) {
        log.info("Saving scoring config configId={} sportType={} clearMatchOverrides={}",
                req.configId(), req.sportType(), clearMatchOverrides);
        SportsScoringConfig config;
        if (req.configId() != null) {
            config = scoringConfigRepo.findByConfigId(req.configId()).orElse(new SportsScoringConfig());
            SportsTournamentConfig tournamentConfig = new SportsTournamentConfig();
            tournamentConfig.setId(req.configId());
            config.setConfig(tournamentConfig);
        } else {
            config = new SportsScoringConfig();
        }

        config.setSportType(normalizeSportType(req.sportType()));
        config.setPeriodsCount(req.periodsCount() != null ? req.periodsCount() : 2);
        config.setPointsToWinPeriod(req.pointsToWinPeriod());
        config.setMustWinByTwo(req.mustWinByTwo() != null ? req.mustWinByTwo() : false);
        config.setPeriodsToWin(req.periodsToWin());
        config.setPeriodDurationMinutes(req.periodDurationMinutes());
        config.setHasOvertime(req.hasOvertime() != null ? req.hasOvertime() : false);
        config.setHasPenaltyShootout(req.hasPenaltyShootout() != null ? req.hasPenaltyShootout() : false);
        config.setTiebreakPointsToWin(req.tiebreakPointsToWin());
        config.setOversPerInnings(req.oversPerInnings());
        config.setMaxOversPerBowler(req.maxOversPerBowler());
        config.setBallsPerOver(req.ballsPerOver() != null ? req.ballsPerOver() : 6);
        config.setBreakDurationMinutes(req.breakDurationMinutes());
        config.setTargetScore(req.targetScore());
        config.setScoringRulesJson(req.scoringRulesJson());

        scoringConfigRepo.save(config);

        if (clearMatchOverrides && req.configId() != null) {
            List<SportsTournamentMatch> matches = matchRepo.findByConfigId(req.configId());
            List<SportsTournamentMatch> overridden = matches.stream()
                    .filter(m -> m.getMatchConfigOverrideJson() != null && !m.getMatchConfigOverrideJson().isBlank())
                    .peek(m -> m.setMatchConfigOverrideJson(null))
                    .toList();
            if (!overridden.isEmpty()) {
                matchRepo.saveAll(overridden);
            }
        }

        return toConfigResponse(config);
    }

    @Transactional(readOnly = true)
    public List<Long> getMatchIdsByConfigId(Long configId) {
        if (configId == null) return Collections.emptyList();
        return matchRepo.findByConfigId(configId).stream()
                .map(SportsTournamentMatch::getId)
                .toList();
    }

    @Transactional(readOnly = true)
    public SportsScoringConfigResponse getScoringConfig(Long configId) {
        return scoringConfigRepo.findByConfigId(configId)
                .map(this::toConfigResponse)
                .orElse(null);
    }

    public SportsScoringConfigResponse getDefaultScoringConfig(String sportType) {
        String normalized = normalizeSportType(sportType);
        return switch (normalized) {
            case "CRICKET", "CRICKET_TENNIS_BALL", "BOX_CRICKET", "GULLY_CRICKET" -> new SportsScoringConfigResponse(
                    null, null, normalized, 2, null, false, null, null, false, false, null,
                    20, 4, 6, 15, null, null
            );
            case "BADMINTON" -> new SportsScoringConfigResponse(
                    null, null, "BADMINTON", 3, 21, true, 2, null, false, false, 30,
                    null, null, null, 5, null, null
            );
            case "PICKLEBALL" -> new SportsScoringConfigResponse(
                    null, null, "PICKLEBALL", 3, 11, true, 2, null, false, false, 15,
                    null, null, null, 5, null, null
            );
            case "SQUASH" -> new SportsScoringConfigResponse(
                    null, null, "SQUASH", 5, 11, true, 3, null, false, false, null,
                    null, null, null, 5, null, null
            );
            case "FOOTBALL", "SOCCER" -> new SportsScoringConfigResponse(
                    null, null, normalized, 2, null, false, null, 45, true, true, null,
                    null, null, null, 15, null, null
            );
            case "BASKETBALL" -> new SportsScoringConfigResponse(
                    null, null, "BASKETBALL", 4, null, false, null, 12, true, false, null,
                    null, null, null, 15, null, null
            );
            case "BEACH_VOLLEYBALL" -> new SportsScoringConfigResponse(
                    null, null, "BEACH_VOLLEYBALL", 3, 21, true, 2, null, false, false, 15,
                    null, null, null, 5, null, null
            );
            case "VOLLEYBALL", "GRASS_VOLLEYBALL", "THROWBALL" -> new SportsScoringConfigResponse(
                    null, null, normalized, 5, 25, true, 3, null, false, false, 15,
                    null, null, null, 5, null, null
            );
            case "TENNIS" -> new SportsScoringConfigResponse(
                    null, null, "TENNIS", 3, 6, false, 2, null, false, false, 7,
                    null, null, null, 10, null, null
            );
            case "TABLE_TENNIS" -> new SportsScoringConfigResponse(
                    null, null, "TABLE_TENNIS", 5, 11, true, 3, null, false, false, null,
                    null, null, null, 5, null, null
            );
            case "KABADDI" -> new SportsScoringConfigResponse(
                    null, null, "KABADDI", 2, null, false, null, 20, true, false, null,
                    null, null, null, 5, null, null
            );
            case "CARROM" -> new SportsScoringConfigResponse(
                    null, null, "CARROM", 8, null, false, null, null, false, false, null,
                    null, null, null, 5, 25, null
            );
            case "CHESS" -> new SportsScoringConfigResponse(
                    null, null, "CHESS", 1, null, false, null, 15, false, false, null,
                    null, null, null, null, null, null
            );
            case "FOOSBALL" -> new SportsScoringConfigResponse(
                    null, null, "FOOSBALL", 5, 5, false, 3, null, false, false, null,
                    null, null, null, 5, 5, null
            );
            case "POOL", "BILLIARDS", "SNOOKER" -> new SportsScoringConfigResponse(
                    null, null, normalized, 5, null, false, 3, null, false, false, null,
                    null, null, null, 5, null, null
            );
            case "DART" -> new SportsScoringConfigResponse(
                    null, null, "DART", 5, null, false, 3, null, false, false, null,
                    null, null, null, 5, 501, null
            );
            case "BOWLING" -> new SportsScoringConfigResponse(
                    null, null, "BOWLING", 3, null, false, null, null, false, false, null,
                    null, null, null, 5, null, null
            );
            case "TUG_OF_WAR" -> new SportsScoringConfigResponse(
                    null, null, "TUG_OF_WAR", 3, null, false, 2, null, false, false, null,
                    null, null, null, 5, null, null
            );
            default -> new SportsScoringConfigResponse(
                    null, null, normalized, 2, null, false, null, null, false, false, null,
                    null, null, null, 10, null, null
            );
        };
    }

    private void updatePeriodScore(SportsTournamentMatch match, Integer periodNumber, Long teamId, int points, String sportType) {
        List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(match.getId());
        SportsMatchPeriodScore period = periods.stream()
                .filter(p -> p.getPeriodNumber().equals(periodNumber))
                .findFirst()
                .orElse(null);

        if (period == null) {
            String label = buildPeriodLabel(sportType, periodNumber);
            period = SportsMatchPeriodScore.builder()
                    .match(match)
                    .periodNumber(periodNumber)
                    .periodLabel(label)
                    .scoreTeamA(0)
                    .scoreTeamB(0)
                    .build();
        }

        boolean isTeamA = match.getTeamA() != null && match.getTeamA().getId().equals(teamId);
        boolean isTeamB = match.getTeamB() != null && match.getTeamB().getId().equals(teamId);
        if (isTeamA) {
            period.setScoreTeamA(period.getScoreTeamA() + points);
        } else if (isTeamB) {
            period.setScoreTeamB(period.getScoreTeamB() + points);
        }

        periodScoreRepo.save(period);
    }

    private void recalculatePeriodScore(SportsTournamentMatch match, Integer periodNumber, String sportType) {
        List<SportsMatchEvent> periodEvents = eventRepo.findByMatchIdAndPeriodNumberAndIsUndoneFalse(match.getId(), periodNumber);

        List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(match.getId());
        SportsMatchPeriodScore period = periods.stream()
                .filter(p -> p.getPeriodNumber().equals(periodNumber))
                .findFirst()
                .orElse(null);

        if (period == null) return;

        int scoreA = 0;
        int scoreB = 0;
        for (SportsMatchEvent e : periodEvents) {
            boolean isTeamA = match.getTeamA() != null && match.getTeamA().getId().equals(e.getTeam().getId());
            boolean isTeamB = match.getTeamB() != null && match.getTeamB().getId().equals(e.getTeam().getId());
            if (isTeamA) scoreA += e.getPointsAwarded();
            else if (isTeamB) scoreB += e.getPointsAwarded();
        }

        period.setScoreTeamA(scoreA);
        period.setScoreTeamB(scoreB);
        periodScoreRepo.save(period);
    }

    private void updateMatchScore(SportsTournamentMatch match, String sportType) {
        List<SportsMatchPeriodScore> periods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(match.getId());
        ScoringEngine engine = engineRegistry.getRequiredEngine(sportType);

        if (POINT_BASED_SPORTS.contains(sportType)) {
            match.setScoreTeamA(engine.formatScoreTeamA(periods));
            match.setScoreTeamB(engine.formatScoreTeamB(periods));
        } else {
            List<SportsMatchEvent> events = eventRepo.findByMatchIdAndIsUndoneFalseOrderByCreatedAt(match.getId());
            int totalA = countPointsForTeam(events, match.getTeamA() != null ? match.getTeamA().getId() : null);
            int totalB = countPointsForTeam(events, match.getTeamB() != null ? match.getTeamB().getId() : null);
            match.setScoreTeamA(String.valueOf(totalA));
            match.setScoreTeamB(String.valueOf(totalB));
        }

        matchRepo.save(match);
    }

    private int countPointsForTeam(List<SportsMatchEvent> events, Long teamId) {
        if (teamId == null) return 0;
        return events.stream()
                .filter(e -> e.getTeam().getId().equals(teamId))
                .mapToInt(SportsMatchEvent::getPointsAwarded)
                .sum();
    }

    private String normalizeSportType(String sportType) {
        if (sportType == null || sportType.isBlank()) return "UNKNOWN";
        return sportType.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[()]+", "")
                .replaceAll("[\\s-]+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
    }

    private String resolveSportType(SportsTournamentMatch match) {
        if (match.getConfig() != null && match.getConfig().getSport() != null) {
            return normalizeSportType(match.getConfig().getSport().getName());
        }
        return scoringConfigRepo.findByConfigId(
                match.getConfig() != null ? match.getConfig().getId() : -1L
        ).map(cfg -> normalizeSportType(cfg.getSportType())).orElse("UNKNOWN");
    }

    private SportsScoringConfig resolveConfig(SportsTournamentMatch match, String sportType) {
        SportsScoringConfig config;
        if (match.getConfig() != null) {
            Optional<SportsScoringConfig> cfg = scoringConfigRepo.findByConfigId(match.getConfig().getId());
            config = cfg.map(this::copyConfig).orElseGet(() -> buildDefaultConfig(sportType));
        } else {
            config = buildDefaultConfig(sportType);
        }

        if (match.getMatchConfigOverrideJson() != null && !match.getMatchConfigOverrideJson().isBlank()) {
            applyConfigOverride(config, match.getMatchConfigOverrideJson());
        }

        return config;
    }

    private SportsScoringConfig copyConfig(SportsScoringConfig src) {
        return SportsScoringConfig.builder()
                .id(src.getId())
                .config(src.getConfig())
                .sportType(src.getSportType())
                .periodsCount(src.getPeriodsCount())
                .pointsToWinPeriod(src.getPointsToWinPeriod())
                .mustWinByTwo(src.getMustWinByTwo())
                .periodsToWin(src.getPeriodsToWin())
                .periodDurationMinutes(src.getPeriodDurationMinutes())
                .hasOvertime(src.getHasOvertime())
                .hasPenaltyShootout(src.getHasPenaltyShootout())
                .tiebreakPointsToWin(src.getTiebreakPointsToWin())
                .oversPerInnings(src.getOversPerInnings())
                .maxOversPerBowler(src.getMaxOversPerBowler())
                .ballsPerOver(src.getBallsPerOver())
                .breakDurationMinutes(src.getBreakDurationMinutes())
                .targetScore(src.getTargetScore())
                .scoringRulesJson(src.getScoringRulesJson())
                .build();
    }

    private void applyConfigOverride(SportsScoringConfig config, String overrideJson) {
        try {
            Map<String, Object> map = objectMapper.readValue(overrideJson, new TypeReference<Map<String, Object>>() {});
            if (map.containsKey("periodsCount") && map.get("periodsCount") != null) {
                config.setPeriodsCount(Integer.parseInt(map.get("periodsCount").toString()));
            }
            if (map.containsKey("periodsToWin") && map.get("periodsToWin") != null) {
                config.setPeriodsToWin(Integer.parseInt(map.get("periodsToWin").toString()));
            }
            if (map.containsKey("pointsToWinPeriod") && map.get("pointsToWinPeriod") != null) {
                config.setPointsToWinPeriod(Integer.parseInt(map.get("pointsToWinPeriod").toString()));
            }
            if (map.containsKey("mustWinByTwo") && map.get("mustWinByTwo") != null) {
                config.setMustWinByTwo(Boolean.parseBoolean(map.get("mustWinByTwo").toString()));
            }
            if (map.containsKey("tiebreakPointsToWin") && map.get("tiebreakPointsToWin") != null) {
                config.setTiebreakPointsToWin(Integer.parseInt(map.get("tiebreakPointsToWin").toString()));
            }
            if (map.containsKey("periodDurationMinutes") && map.get("periodDurationMinutes") != null) {
                config.setPeriodDurationMinutes(Integer.parseInt(map.get("periodDurationMinutes").toString()));
            }
            if (map.containsKey("hasOvertime") && map.get("hasOvertime") != null) {
                config.setHasOvertime(Boolean.parseBoolean(map.get("hasOvertime").toString()));
            }
            if (map.containsKey("hasPenaltyShootout") && map.get("hasPenaltyShootout") != null) {
                config.setHasPenaltyShootout(Boolean.parseBoolean(map.get("hasPenaltyShootout").toString()));
            }
            if (map.containsKey("oversPerInnings") && map.get("oversPerInnings") != null) {
                config.setOversPerInnings(Integer.parseInt(map.get("oversPerInnings").toString()));
            }
            if (map.containsKey("maxOversPerBowler") && map.get("maxOversPerBowler") != null) {
                config.setMaxOversPerBowler(Integer.parseInt(map.get("maxOversPerBowler").toString()));
            }
            if (map.containsKey("ballsPerOver") && map.get("ballsPerOver") != null) {
                config.setBallsPerOver(Integer.parseInt(map.get("ballsPerOver").toString()));
            }
            if (map.containsKey("targetScore") && map.get("targetScore") != null) {
                config.setTargetScore(Integer.parseInt(map.get("targetScore").toString()));
            }
            if (map.containsKey("breakDurationMinutes") && map.get("breakDurationMinutes") != null) {
                config.setBreakDurationMinutes(Integer.parseInt(map.get("breakDurationMinutes").toString()));
            }
        } catch (Exception e) {
            log.warn("Failed to parse matchConfigOverrideJson: {}", overrideJson, e);
        }
    }

    private SportsScoringConfig buildDefaultConfig(String sportType) {
        String normalized = normalizeSportType(sportType);
        return switch (normalized) {
            case "CRICKET", "CRICKET_TENNIS_BALL", "BOX_CRICKET", "GULLY_CRICKET" -> SportsScoringConfig.builder()
                    .sportType(normalized).periodsCount(2).oversPerInnings(20)
                    .maxOversPerBowler(4).ballsPerOver(6).breakDurationMinutes(15).build();
            case "BADMINTON" -> SportsScoringConfig.builder()
                    .sportType("BADMINTON").periodsCount(3).pointsToWinPeriod(21)
                    .mustWinByTwo(true).periodsToWin(2).tiebreakPointsToWin(30).build();
            case "PICKLEBALL" -> SportsScoringConfig.builder()
                    .sportType("PICKLEBALL").periodsCount(3).pointsToWinPeriod(11)
                    .mustWinByTwo(true).periodsToWin(2).tiebreakPointsToWin(15).build();
            case "SQUASH" -> SportsScoringConfig.builder()
                    .sportType("SQUASH").periodsCount(5).pointsToWinPeriod(11)
                    .mustWinByTwo(true).periodsToWin(3).build();
            case "FOOTBALL", "SOCCER" -> SportsScoringConfig.builder()
                    .sportType(normalized).periodsCount(2).periodDurationMinutes(45)
                    .hasOvertime(true).hasPenaltyShootout(true).build();
            case "BASKETBALL" -> SportsScoringConfig.builder()
                    .sportType("BASKETBALL").periodsCount(4).periodDurationMinutes(12)
                    .hasOvertime(true).build();
            case "BEACH_VOLLEYBALL" -> SportsScoringConfig.builder()
                    .sportType("BEACH_VOLLEYBALL").periodsCount(3).pointsToWinPeriod(21)
                    .mustWinByTwo(true).periodsToWin(2).tiebreakPointsToWin(15).build();
            case "VOLLEYBALL", "GRASS_VOLLEYBALL", "THROWBALL" -> SportsScoringConfig.builder()
                    .sportType(normalized).periodsCount(5).pointsToWinPeriod(25)
                    .mustWinByTwo(true).periodsToWin(3).tiebreakPointsToWin(15).build();
            case "TENNIS" -> SportsScoringConfig.builder()
                    .sportType("TENNIS").periodsCount(3).pointsToWinPeriod(6)
                    .periodsToWin(2).tiebreakPointsToWin(7).build();
            case "TABLE_TENNIS" -> SportsScoringConfig.builder()
                    .sportType("TABLE_TENNIS").periodsCount(5).pointsToWinPeriod(11)
                    .mustWinByTwo(true).periodsToWin(3).build();
            case "KABADDI" -> SportsScoringConfig.builder()
                    .sportType("KABADDI").periodsCount(2).periodDurationMinutes(20)
                    .hasOvertime(true).build();
            case "CARROM" -> SportsScoringConfig.builder()
                    .sportType("CARROM").periodsCount(8).targetScore(25).breakDurationMinutes(5).build();
            case "CHESS" -> SportsScoringConfig.builder()
                    .sportType("CHESS").periodsCount(1).build();
            case "FOOSBALL" -> SportsScoringConfig.builder()
                    .sportType("FOOSBALL").periodsCount(5).pointsToWinPeriod(5).periodsToWin(3).build();
            case "POOL", "BILLIARDS", "SNOOKER" -> SportsScoringConfig.builder()
                    .sportType(normalized).periodsCount(5).periodsToWin(3).build();
            case "DART" -> SportsScoringConfig.builder()
                    .sportType("DART").periodsCount(5).periodsToWin(3).build();
            case "BOWLING" -> SportsScoringConfig.builder()
                    .sportType("BOWLING").periodsCount(3).build();
            case "TUG_OF_WAR" -> SportsScoringConfig.builder()
                    .sportType("TUG_OF_WAR").periodsCount(3).periodsToWin(2).build();
            default -> SportsScoringConfig.builder()
                    .sportType(normalized).periodsCount(2).build();
        };
    }

    private String buildPeriodLabel(String sportType, int periodNumber) {
        return switch (normalizeSportType(sportType)) {
            case "BADMINTON", "VOLLEYBALL", "BEACH_VOLLEYBALL", "GRASS_VOLLEYBALL",
                 "TENNIS", "TABLE_TENNIS", "PICKLEBALL", "SQUASH", "THROWBALL" -> "Set " + periodNumber;
            case "FOOTBALL", "SOCCER", "KABADDI" -> periodNumber <= 2
                    ? (periodNumber == 1 ? "1st Half" : "2nd Half")
                    : "Extra Time " + (periodNumber - 2);
            case "BASKETBALL" -> "Q" + periodNumber;
            case "CARROM" -> "Board " + periodNumber;
            case "CHESS", "FOOSBALL", "BOWLING" -> "Game " + periodNumber;
            case "POOL", "BILLIARDS", "SNOOKER" -> "Frame " + periodNumber;
            case "DART" -> "Leg " + periodNumber;
            case "TUG_OF_WAR" -> "Round " + periodNumber;
            default -> "Period " + periodNumber;
        };
    }

    private Map<String, Object> parseStatsJson(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Failed to parse stats JSON", e);
            return Collections.emptyMap();
        }
    }

    private SportsGenericScoreResponse toResponse(SportsMatchEvent event) {
        SportsAuctionPlayer secondaryPlayer = null;
        if (event.getSecondaryPlayerId() != null) {
            secondaryPlayer = playerRepo.findById(event.getSecondaryPlayerId()).orElse(null);
        }

        return new SportsGenericScoreResponse(
                event.getId(),
                event.getMatch().getId(),
                event.getTeam().getId(),
                event.getTeam().getTeamName(),
                event.getPlayer() != null ? event.getPlayer().getId() : null,
                event.getPlayer() != null ? event.getPlayer().getPlayerName() : null,
                event.getEventType(),
                event.getPeriodNumber(),
                event.getMatchMinute(),
                event.getPointsAwarded(),
                event.getDescription(),
                event.getSecondaryPlayerId(),
                secondaryPlayer != null ? secondaryPlayer.getPlayerName() : null,
                event.getCreatedAt() != null ? event.getCreatedAt().toString() : null
        );
    }

    private SportsScoringConfigResponse toConfigResponse(SportsScoringConfig config) {
        return new SportsScoringConfigResponse(
                config.getId(),
                config.getConfig() != null ? config.getConfig().getId() : null,
                config.getSportType(),
                config.getPeriodsCount(),
                config.getPointsToWinPeriod(),
                config.getMustWinByTwo(),
                config.getPeriodsToWin(),
                config.getPeriodDurationMinutes(),
                config.getHasOvertime(),
                config.getHasPenaltyShootout(),
                config.getTiebreakPointsToWin(),
                config.getOversPerInnings(),
                config.getMaxOversPerBowler(),
                config.getBallsPerOver(),
                config.getBreakDurationMinutes(),
                config.getTargetScore(),
                config.getScoringRulesJson()
        );
    }

    @Transactional
    public SportsTournamentMatch updateMatchConfigOverride(Long matchId, String overrideJson) {
        log.info("Updating match config override matchId={}", matchId);
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        match.setMatchConfigOverrideJson(overrideJson);
        match = matchRepo.save(match);

        String sportType = resolveSportType(match);
        List<SportsMatchPeriodScore> allPeriods = periodScoreRepo.findByMatchIdOrderByPeriodNumber(match.getId());
        if (!allPeriods.isEmpty()) {
            updateMatchScore(match, sportType);
            for (SportsMatchPeriodScore ps : allPeriods) {
                finishIfWonBy(match, ps.getPeriodNumber(), sportType);
            }
        }

        return match;
    }

    @Transactional(readOnly = true)
    public SportsScoringConfigResponse getEffectiveMatchConfig(Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        String sportType = resolveSportType(match);
        SportsScoringConfig config = resolveConfig(match, sportType);
        return toConfigResponse(config);
    }

    private String extractCompetitorName(SportsTournamentMatch m, boolean isHome) {
        if (m == null) return isHome ? "Competitor A" : "Competitor B";
        if (isHome) {
            if (m.getTeamA() != null) return m.getTeamA().getTeamName();
            if (m.getPlaceholderTeamA() != null && !m.getPlaceholderTeamA().isBlank()) return m.getPlaceholderTeamA();
            return extractNote(m.getMatchNotes(), "homeName", "Competitor A");
        } else {
            if (m.getTeamB() != null) return m.getTeamB().getTeamName();
            if (m.getPlaceholderTeamB() != null && !m.getPlaceholderTeamB().isBlank()) return m.getPlaceholderTeamB();
            return extractNote(m.getMatchNotes(), "awayName", "Competitor B");
        }
    }

    private String extractNote(String notes, String key, String fallback) {
        if (notes == null || notes.isBlank()) return fallback;
        try {
            String pattern = "\"" + key + "\":\"([^\"]*)\"";
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(pattern).matcher(notes);
            if (matcher.find()) {
                String val = matcher.group(1);
                if (val != null && !val.isBlank() && !"dummy".equalsIgnoreCase(val)) {
                    return val;
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    @Transactional
    public void ensureTeamsForMatch(SportsTournamentMatch match) {
        if (match == null) return;
        boolean modified = false;

        String homeName = match.getTeamA() != null ? match.getTeamA().getTeamName() : (
                match.getPlaceholderTeamA() != null && !match.getPlaceholderTeamA().isBlank()
                        ? match.getPlaceholderTeamA()
                        : extractNote(match.getMatchNotes(), "homeName", null)
        );

        String awayName = match.getTeamB() != null ? match.getTeamB().getTeamName() : (
                match.getPlaceholderTeamB() != null && !match.getPlaceholderTeamB().isBlank()
                        ? match.getPlaceholderTeamB()
                        : extractNote(match.getMatchNotes(), "awayName", null)
        );

        if (match.getTeamA() == null && isRealParticipantName(homeName)) {
            SportsAuctionTeam teamA = resolveOrCreateTeam(match, homeName, "#6366f1");
            if (teamA != null) {
                match.setTeamA(teamA);
                modified = true;
            }
        }

        if (match.getTeamB() == null && isRealParticipantName(awayName)) {
            SportsAuctionTeam teamB = resolveOrCreateTeam(match, awayName, "#f97316");
            if (teamB != null) {
                match.setTeamB(teamB);
                modified = true;
            }
        }

        if (modified) {
            matchRepo.save(match);
        }
    }

    private boolean isRealParticipantName(String name) {
        return name != null && !name.isBlank() && !"TBD".equalsIgnoreCase(name)
                && !"BYE".equalsIgnoreCase(name) && !"dummy".equalsIgnoreCase(name);
    }

    private SportsAuctionTeam resolveOrCreateTeam(SportsTournamentMatch match, String teamName, String defaultColor) {
        if (!isRealParticipantName(teamName)) return null;
        String cleanName = teamName.trim();

        Long eventId = (match.getConfig() != null && match.getConfig().getEvent() != null)
                ? match.getConfig().getEvent().getId()
                : null;

        if (eventId != null) {
            List<SportsAuctionTeam> existing = teamRepo.findByEventIdOrderByTeamName(eventId);
            for (SportsAuctionTeam t : existing) {
                if (t.getTeamName() != null && t.getTeamName().equalsIgnoreCase(cleanName)) {
                    return t;
                }
            }
        }

        if (match.getConfig() != null && match.getConfig().getId() != null) {
            List<SportsAuctionTeam> existingCfg = teamRepo.findByConfigIdOrderByTeamName(match.getConfig().getId());
            for (SportsAuctionTeam t : existingCfg) {
                if (t.getTeamName() != null && t.getTeamName().equalsIgnoreCase(cleanName)) {
                    return t;
                }
            }
        }

        SportsAuctionTeam newTeam = SportsAuctionTeam.builder()
                .community(match.getCommunity() != null ? match.getCommunity() : (match.getConfig() != null ? match.getConfig().getCommunity() : null))
                .event(match.getConfig() != null ? match.getConfig().getEvent() : null)
                .teamName(cleanName)
                .totalBudget(0L)
                .remainingBudget(0L)
                .spent(0L)
                .colorHex(defaultColor)
                .build();
        return teamRepo.save(newTeam);
    }

    private Long resolveRequestedTeamId(SportsTournamentMatch match, Long requestedTeamId) {
        if (requestedTeamId == null) return null;
        if (match.getTeamA() != null && match.getTeamA().getId().equals(requestedTeamId)) {
            return match.getTeamA().getId();
        }
        if (match.getTeamB() != null && match.getTeamB().getId().equals(requestedTeamId)) {
            return match.getTeamB().getId();
        }
        // Fallback for side-based IDs (0 or 1 = side A, 2 = side B)
        if ((requestedTeamId == 0L || requestedTeamId == 1L) && match.getTeamA() != null) {
            return match.getTeamA().getId();
        }
        if (requestedTeamId == 2L && match.getTeamB() != null) {
            return match.getTeamB().getId();
        }
        return requestedTeamId;
    }
}
