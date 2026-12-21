package com.manacommunity.api.sports.scheduler;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.BallEventRequest;
import com.manacommunity.api.sports.dto.BallEventResponse;
import com.manacommunity.api.sports.dto.EditBallRequest;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse;
import com.manacommunity.api.sports.util.AuctionCaptains;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse.BatterState;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse.BowlerState;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse.InningsState;
import com.manacommunity.api.sports.model.DismissalType;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsMatchBallEventRepository;
import com.manacommunity.api.sports.repository.SportsScoringCommandRepository;
import com.manacommunity.api.sports.repository.SportsScoringCorrectionRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.repository.SportsScoringConfigRepository;
import com.manacommunity.api.sports.service.SportsMatchEventOutboxRelay;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import com.manacommunity.api.sports.util.CricketScoringRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsLiveScoringService {

    private final SportsMatchBallEventRepository ballRepo;
    private final SportsTournamentMatchRepository matchRepo;
    private final SportsAuctionPlayerRepository playerRepo;
    private final SportsScoringCommandRepository commandRepo;
    private final SportsScoringCorrectionRepository correctionRepo;
    private final SportsScoringAuthorizationService authService;
    private final SportsScoringConfigRepository scoringConfigRepo;
    private final SportsTournamentResultNotifier resultNotifier;
    private final ObjectMapper objectMapper;
    private final SportsScorerConcurrencySupport concurrencySupport;
    private final SportsMatchEventOutboxRelay outboxRelay;
    private final SportsMatchResultService matchResultService;

    /** Statuses in which no more balls may be recorded. */
    private static final Set<MatchStatus> CLOSED_STATUSES = EnumSet.of(
            MatchStatus.DRAFT, MatchStatus.COMPLETED, MatchStatus.SUSPENDED, MatchStatus.POSTPONED,
            MatchStatus.ABANDONED, MatchStatus.NO_RESULT, MatchStatus.CANCELLED, MatchStatus.FORFEITED,
            MatchStatus.WALKOVER, MatchStatus.UNDER_REVIEW, MatchStatus.BYE, MatchStatus.AUTO_ADVANCED);

    @Transactional
    public BallEventResponse recordBall(BallEventRequest req, Long userId) {
        log.info("Recording ball event matchId={} innings={} batsmanId={} bowlerId={} userId={}",
                req.matchId(), req.inningsNumber(), req.batsmanId(), req.bowlerId(), userId);

        // 1. Idempotency check: if commandId was previously processed, return snapshot
        if (req.commandId() != null) {
            Optional<SportsScoringCommand> existingCmd = commandRepo.findByCommandId(req.commandId());
            if (existingCmd.isPresent() && existingCmd.get().getResponseSnapshot() != null) {
                log.info("Idempotent hit for commandId={}", req.commandId());
                try {
                    return objectMapper.readValue(existingCmd.get().getResponseSnapshot(), BallEventResponse.class);
                } catch (JsonProcessingException e) {
                    log.warn("Failed to deserialize cached response for commandId={}", req.commandId(), e);
                }
            }
        }
        validateRequest(req);

        // 2. Lock match before authorization check so Hibernate L1 cache never caches a stale @Version
        SportsTournamentMatch match = lockMatch(req.matchId());

        if (userId != null) {
            authService.validateScorerForMatch(req.matchId(), userId);
        }

        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, req.expectedVersion(), req.fencingToken());
        }

        requireOpenForScoring(match);

        MatchRules rules = rulesFor(match);
        List<SportsMatchBallEvent> existing = activeBalls(req.matchId(), req.inningsNumber());
        requireInningsOpen(match, req.inningsNumber(), existing, rules);

        int deliveryNumber = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getDeliveryNumber() + 1;

        int prevRuns = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getTotalRuns();
        int prevWickets = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getTotalWickets();

        int ballRuns = (req.runsScored() != null ? req.runsScored() : 0)
                     + (req.extrasRuns() != null ? req.extrasRuns() : 0);
        int newTotalRuns = prevRuns + ballRuns;

        boolean isWicket = Boolean.TRUE.equals(req.isWicket());
        int newTotalWickets = prevWickets + (isWicket ? 1 : 0);

        int bpo = rules.ballsPerOver();
        boolean isLegalDelivery = CricketScoringRules.isLegalDelivery(req.extrasType());
        int legalBalls = countLegalBalls(existing) + (isLegalDelivery ? 1 : 0);
        int overNumber = isLegalDelivery ? (legalBalls - 1) / bpo : legalBalls / bpo;
        int ballInOver = legalBalls > 0 ? ((legalBalls - 1) % bpo) + 1 : 0;
        String totalOvers = legalBalls > 0 ? ((legalBalls - 1) / bpo) + "." + ballInOver : "0.0";

        boolean teamABats = isTeamABatting(match, req.inningsNumber());
        SportsAuctionTeam batTeam = teamABats ? match.getTeamA() : match.getTeamB();
        SportsAuctionTeam bowlTeam = teamABats ? match.getTeamB() : match.getTeamA();

        SportsAuctionPlayer batsman = requestedPlayer(req.batsmanId(), match, batTeam, "Striker");
        if (batsman == null && !existing.isEmpty()) {
            batsman = existing.get(existing.size() - 1).getBatsman();
        }
        if (batsman == null) {
            batsman = fallbackPlayer(match, batTeam, 0, "Striker", teamABats ? "Team A" : "Team B");
        }

        SportsAuctionPlayer bowler = requestedPlayer(req.bowlerId(), match, bowlTeam, "Bowler");
        if (bowler == null && !existing.isEmpty()) {
            bowler = existing.get(existing.size() - 1).getBowler();
        }
        if (bowler == null) {
            bowler = fallbackPlayer(match, bowlTeam, 1, "Bowler", teamABats ? "Team B" : "Team A");
        }
        SportsAuctionPlayer nonStriker = requestedPlayer(req.nonStrikerId(), match, batTeam, "Non-striker");
        SportsAuctionPlayer dismissedPlayer = requestedPlayer(req.dismissedPlayerId(), match, batTeam, "Dismissed batter");
        SportsAuctionPlayer fielder = requestedPlayer(req.fielderId(), match, bowlTeam, "Fielder");

        if (nonStriker != null && Objects.equals(nonStriker.getId(), batsman.getId())) {
            throw new InvalidInputException("The striker and non-striker must be different players.");
        }
        if (dismissedPlayer != null && !Objects.equals(dismissedPlayer.getId(), batsman.getId())
                && (nonStriker == null || !Objects.equals(dismissedPlayer.getId(), nonStriker.getId()))) {
            throw new InvalidInputException("Only the striker or non-striker can be dismissed.");
        }
        requireBowlerHasOversLeft(existing, bowler, rules, isLegalDelivery);

        if (match.getStatus() != MatchStatus.LIVE) {
            match.setStatus(MatchStatus.LIVE);
        }
        if (match.getStartedAt() == null) match.setStartedAt(LocalDateTime.now());

        SportsMatchBallEvent event = SportsMatchBallEvent.builder()
                .match(match)
                .commandId(req.commandId())
                .inningsNumber(req.inningsNumber())
                .overNumber(overNumber)
                .ballNumber(ballInOver)
                .deliveryNumber(deliveryNumber)
                .runsScored(req.runsScored() != null ? req.runsScored() : 0)
                .isBoundary(Boolean.TRUE.equals(req.isBoundary()))
                .isSix(Boolean.TRUE.equals(req.isSix()))
                .extrasType(req.extrasType())
                .extrasRuns(req.extrasRuns() != null ? req.extrasRuns() : 0)
                .isWicket(isWicket)
                .dismissalType(req.dismissalType() != null ? DismissalType.valueOf(req.dismissalType()) : null)
                .dismissedPlayer(dismissedPlayer)
                .fielder(fielder)
                .batsman(batsman)
                .nonStriker(nonStriker)
                .bowler(bowler)
                .totalRuns(newTotalRuns)
                .totalWickets(newTotalWickets)
                .totalOvers(totalOvers)
                .commentary(req.commentary())
                .isUndone(false)
                .createdBy(userId)
                .build();

        ballRepo.save(event);

        String scoreFormatted = newTotalRuns + "/" + newTotalWickets + " (" + totalOvers + " ov)";
        if (teamABats) {
            match.setScoreTeamA(scoreFormatted);
        } else {
            match.setScoreTeamB(scoreFormatted);
        }
        SportsTournamentMatch saved = matchRepo.save(match);
        if (saved != null) {
            match = saved;
        }

        // A chase ends on reaching the target, running out of overs or losing the last wicket.
        // Completion writes the result, scorecard, statistics and bracket in this same
        // transaction, so a failure there rejects the ball instead of leaving half a result.
        if (req.inningsNumber() == 2) {
            List<SportsMatchBallEvent> first = activeBalls(match.getId(), 1);
            boolean reached = !first.isEmpty()
                    && newTotalRuns > first.get(first.size() - 1).getTotalRuns();
            if (reached || isAllBowled(legalBalls, newTotalWickets, rules)) {
                matchResultService.completeFromLiveScoring(match.getId(), bpo);
                notifyResult(match.getId());
            }
        }

        BallEventResponse response = toBallEventResponse(event);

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
                    .sequenceNo((long) deliveryNumber)
                    .commandType("RECORD_BALL")
                    .payload(payloadJson)
                    .responseSnapshot(responseJson)
                    .appliedBy(userId)
                    .appliedAt(LocalDateTime.now())
                    .build();
            commandRepo.save(cmd);
        }

        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(match.getId(), "BALL_SCORED", response);
        }

        return response;
    }

    /**
     * Replaces the last delivery of an innings in one transaction: either the old ball is
     * swapped for the corrected one, or nothing changes. Requested players replace the old
     * ones when supplied; otherwise existing players stay as recorded.
     */
    @Transactional
    public BallEventResponse correctLastBall(BallEventRequest req, Long userId) {
        validateInnings(req.inningsNumber());
        if (req.commandId() != null) {
            Optional<SportsScoringCommand> done = commandRepo.findByCommandId(req.commandId());
            if (done.isPresent() && done.get().getResponseSnapshot() != null) {
                return recordBall(req, userId);
            }
        }
        List<SportsMatchBallEvent> balls = activeBalls(req.matchId(), req.inningsNumber());
        if (balls.isEmpty()) throw new InvalidInputException("No balls to correct for this innings.");
        SportsMatchBallEvent original = balls.get(balls.size() - 1);

        Long resolvedBatsmanId = req.batsmanId() != null && req.batsmanId() > 0
                ? req.batsmanId() : idOf(original.getBatsman());
        Long resolvedNonStrikerId = req.nonStrikerId() != null && req.nonStrikerId() > 0
                ? req.nonStrikerId() : idOf(original.getNonStriker());
        Long resolvedBowlerId = req.bowlerId() != null && req.bowlerId() > 0
                ? req.bowlerId() : idOf(original.getBowler());

        BallEventRequest corrected = new BallEventRequest(
                req.matchId(), req.inningsNumber(),
                resolvedBatsmanId, resolvedNonStrikerId, resolvedBowlerId,
                req.runsScored(), req.isBoundary(), req.isSix(), req.extrasType(), req.extrasRuns(),
                original.getIsWicket(),
                original.getDismissalType() != null ? original.getDismissalType().name() : null,
                idOf(original.getDismissedPlayer()), idOf(original.getFielder()),
                req.commentary(), req.commandId(), null, req.fencingToken());

        // The version is checked once, by the undo, before anything changes the match.
        undoLastBall(req.matchId(), req.inningsNumber(), userId, req.expectedVersion(), req.fencingToken());
        return recordBall(corrected, userId);
    }

    /**
     * Edits any active delivery in an innings (runs, extras, striker, non-striker, bowler,
     * wicket details, or commentary) and recalculates cumulative totals for the innings.
     */
    @Transactional
    public BallEventResponse editBall(Long matchId, Long ballId, EditBallRequest req, Long userId) {
        if (matchId == null || ballId == null) {
            throw new InvalidInputException("matchId and ballId are required.");
        }
        String extrasType = req.extrasType() != null && !req.extrasType().isBlank()
                ? req.extrasType().trim().toUpperCase(Locale.ROOT)
                : null;
        int extrasRuns = extrasType != null
                ? (req.extrasRuns() != null ? req.extrasRuns()
                        : ("WIDE".equals(extrasType) || "NO_BALL".equals(extrasType) ? 1 : 0))
                : 0;
        int runsScored = req.runsScored() != null ? req.runsScored() : 0;

        validateBallPayload(
                req.inningsNumber(), runsScored, extrasRuns, extrasType,
                req.isWicket(), req.dismissalType(), req.dismissedPlayerId());

        SportsTournamentMatch match = lockMatch(matchId);
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, req.expectedVersion(), req.fencingToken());
        }
        final boolean wasCompleted = match.getStatus() == MatchStatus.COMPLETED;
        if (wasCompleted) {
            matchResultService.reopenForScoreAdjustment(match);
        } else if (match.getStatus() != MatchStatus.SUSPENDED && CLOSED_STATUSES.contains(match.getStatus())) {
            throw new InvalidInputException("This match is " + match.getStatus().name() + " and cannot be rescored.");
        }

        SportsMatchBallEvent target = ballRepo.findById(ballId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsMatchBallEvent", ballId));
        if (target.getMatch() == null || !Objects.equals(target.getMatch().getId(), matchId)
                || Boolean.TRUE.equals(target.getIsUndone())) {
            throw new InvalidInputException("Ball event does not belong to active scoring for this match.");
        }
        int inningsNumber = target.getInningsNumber();
        if (!Objects.equals(inningsNumber, req.inningsNumber())) {
            throw new InvalidInputException("Ball event belongs to innings " + inningsNumber + ".");
        }

        boolean teamABats = isTeamABatting(match, inningsNumber);
        SportsAuctionTeam batTeam = teamABats ? match.getTeamA() : match.getTeamB();
        SportsAuctionTeam bowlTeam = teamABats ? match.getTeamB() : match.getTeamA();

        SportsAuctionPlayer batsman = req.batsmanId() != null && req.batsmanId() > 0
                ? requestedPlayer(req.batsmanId(), match, batTeam, "Striker")
                : target.getBatsman();
        SportsAuctionPlayer nonStriker = req.nonStrikerId() != null && req.nonStrikerId() > 0
                ? requestedPlayer(req.nonStrikerId(), match, batTeam, "Non-striker")
                : target.getNonStriker();
        SportsAuctionPlayer bowler = req.bowlerId() != null && req.bowlerId() > 0
                ? requestedPlayer(req.bowlerId(), match, bowlTeam, "Bowler")
                : target.getBowler();

        if (nonStriker != null && batsman != null && Objects.equals(nonStriker.getId(), batsman.getId())) {
            throw new InvalidInputException("The striker and non-striker must be different players.");
        }

        boolean isWicket = req.isWicket() != null
                ? Boolean.TRUE.equals(req.isWicket())
                : Boolean.TRUE.equals(target.getIsWicket());
        DismissalType dismissal = null;
        SportsAuctionPlayer dismissedPlayer = null;
        SportsAuctionPlayer fielder = null;
        if (isWicket) {
            dismissal = req.dismissalType() != null && !req.dismissalType().isBlank()
                    ? DismissalType.valueOf(req.dismissalType())
                    : target.getDismissalType();
            dismissedPlayer = req.dismissedPlayerId() != null && req.dismissedPlayerId() > 0
                    ? requestedPlayer(req.dismissedPlayerId(), match, batTeam, "Dismissed batter")
                    : (target.getDismissedPlayer() != null ? target.getDismissedPlayer() : batsman);
            if (dismissedPlayer != null && batsman != null && !Objects.equals(dismissedPlayer.getId(), batsman.getId())
                    && (nonStriker == null || !Objects.equals(dismissedPlayer.getId(), nonStriker.getId()))) {
                throw new InvalidInputException("Only the striker or non-striker can be dismissed.");
            }
            fielder = req.fielderId() != null && req.fielderId() > 0
                    ? requestedPlayer(req.fielderId(), match, bowlTeam, "Fielder")
                    : target.getFielder();
        }

        target.setRunsScored(runsScored);
        target.setIsBoundary(Boolean.TRUE.equals(req.isBoundary()) || runsScored == 4 || runsScored == 6);
        target.setIsSix(Boolean.TRUE.equals(req.isSix()) || runsScored == 6);
        target.setExtrasType(extrasType);
        target.setExtrasRuns(extrasRuns);
        target.setIsWicket(isWicket);
        target.setDismissalType(dismissal);
        target.setDismissedPlayer(dismissedPlayer);
        target.setFielder(fielder);
        target.setBatsman(batsman);
        target.setNonStriker(nonStriker);
        target.setBowler(bowler);
        if (req.commentary() != null) {
            target.setCommentary(req.commentary());
        }
        ballRepo.save(target);

        MatchRules rules = rulesFor(match);
        List<SportsMatchBallEvent> innBalls = activeBalls(matchId, inningsNumber).stream()
                .map(b -> Objects.equals(b.getId(), target.getId()) ? target : b)
                .toList();

        if (rules.maxOversPerBowler() != null && CricketScoringRules.isLegalDelivery(extrasType)
                && bowler != null && bowler.getId() != null) {
            long bowled = innBalls.stream()
                    .filter(b -> CricketScoringRules.isLegalDelivery(b.getExtrasType()))
                    .filter(b -> b.getBowler() != null && Objects.equals(b.getBowler().getId(), bowler.getId()))
                    .count();
            if (bowled > (long) rules.maxOversPerBowler() * rules.ballsPerOver()) {
                throw new InvalidInputException(bowler.getPlayerName() + " has already bowled the maximum "
                        + rules.maxOversPerBowler() + " overs.");
            }
        }

        recalculateInningsTotals(match, inningsNumber, innBalls, rules);
        SportsTournamentMatch saved = matchRepo.save(match);
        if (saved != null) {
            match = saved;
        }

        List<SportsMatchBallEvent> secondInnBalls = inningsNumber == 2 ? innBalls : activeBalls(match.getId(), 2);
        if (!secondInnBalls.isEmpty()) {
            SportsMatchBallEvent latest2 = secondInnBalls.get(secondInnBalls.size() - 1);
            List<SportsMatchBallEvent> firstInnBalls = inningsNumber == 1 ? innBalls : activeBalls(match.getId(), 1);
            boolean reached = !firstInnBalls.isEmpty()
                    && latest2.getTotalRuns() > firstInnBalls.get(firstInnBalls.size() - 1).getTotalRuns();
            int legalBalls2 = countLegalBalls(secondInnBalls);
            if (reached || isAllBowled(legalBalls2, latest2.getTotalWickets(), rules)) {
                matchResultService.completeFromLiveScoring(match.getId(), rules.ballsPerOver());
                notifyResult(match.getId());
            } else if (wasCompleted) {
                matchResultService.clearDownstreamAdvancement(match);
            }
        } else if (wasCompleted) {
            matchResultService.clearDownstreamAdvancement(match);
        }

        correctionRepo.save(SportsScoringCorrection.builder()
                .match(match)
                .originalEventId(target.getId())
                .correctionType("EDIT_BALL")
                .reason(req.reason().trim())
                .correctedBy(userId != null ? userId : target.getCreatedBy())
                .createdAt(LocalDateTime.now())
                .build());

        BallEventResponse response = toBallEventResponse(target);
        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(match.getId(), "BALL_EDITED", response);
        }
        return response;
    }

    private void recalculateInningsTotals(SportsTournamentMatch match,
                                          int inningsNumber,
                                          List<SportsMatchBallEvent> innBalls,
                                          MatchRules rules) {
        int bpo = rules.ballsPerOver();
        int runningRuns = 0;
        int runningWickets = 0;
        int legalBalls = 0;
        String finalOvers = "0.0";
        for (SportsMatchBallEvent b : innBalls) {
            int runs = (b.getRunsScored() != null ? b.getRunsScored() : 0)
                     + (b.getExtrasRuns() != null ? b.getExtrasRuns() : 0);
            runningRuns += runs;
            if (Boolean.TRUE.equals(b.getIsWicket())) {
                runningWickets += 1;
            }
            boolean legal = CricketScoringRules.isLegalDelivery(b.getExtrasType());
            if (legal) {
                legalBalls += 1;
            }
            int overNumber = legal ? (legalBalls - 1) / bpo : legalBalls / bpo;
            int ballInOver = legalBalls > 0 ? ((legalBalls - 1) % bpo) + 1 : 0;
            finalOvers = legalBalls > 0 ? ((legalBalls - 1) / bpo) + "." + ballInOver : "0.0";
            b.setOverNumber(overNumber);
            b.setBallNumber(ballInOver);
            b.setTotalRuns(runningRuns);
            b.setTotalWickets(runningWickets);
            b.setTotalOvers(finalOvers);
        }
        ballRepo.saveAll(innBalls);

        String scoreFormatted = runningRuns + "/" + runningWickets + " (" + finalOvers + " ov)";
        if (isTeamABatting(match, inningsNumber)) {
            match.setScoreTeamA(scoreFormatted);
        } else {
            match.setScoreTeamB(scoreFormatted);
        }
    }

    @Transactional
    public BallEventResponse undoLastBall(Long matchId, Integer inningsNumber) {
        return undoLastBall(matchId, inningsNumber, null, null, null);
    }

    @Transactional
    public BallEventResponse undoLastBall(Long matchId,
                                          Integer inningsNumber,
                                          Long userId,
                                          Long expectedVersion,
                                          Long fencingToken) {
        log.info("Undoing last ball matchId={} innings={} userId={}", matchId, inningsNumber, userId);
        validateInnings(inningsNumber);
        SportsTournamentMatch lockedMatch = concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(matchId)
                : null;
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null && lockedMatch != null) {
            concurrencySupport.validateVersionAndLease(lockedMatch, userId, expectedVersion, fencingToken);
        }
        List<SportsMatchBallEvent> balls = activeBalls(matchId, inningsNumber);
        if (balls.isEmpty()) throw new InvalidInputException("No balls to undo for this innings.");
        if (inningsNumber == 1 && !activeBalls(matchId, 2).isEmpty()) {
            throw new InvalidInputException("Undo the second innings before changing the first.");
        }

        SportsMatchBallEvent last = balls.get(balls.size() - 1);
        SportsTournamentMatch match = lockedMatch != null ? lockedMatch : last.getMatch();
        if (match.getStatus() == MatchStatus.COMPLETED) {
            // Takes back the result, scorecard, statistics, standings and bracket placing, or
            // refuses (and undoes nothing) when the next match has already started.
            matchResultService.reopenForCorrection(match);
        } else if (match.getStatus() != MatchStatus.SUSPENDED && CLOSED_STATUSES.contains(match.getStatus())) {
            throw new InvalidInputException("This match is " + match.getStatus().name() + " and cannot be rescored.");
        }

        last.setIsUndone(true);
        ballRepo.save(last);

        String score = "0/0 (0.0 ov)";
        if (balls.size() > 1) {
            SportsMatchBallEvent prev = balls.get(balls.size() - 2);
            score = prev.getTotalRuns() + "/" + prev.getTotalWickets() + " (" + prev.getTotalOvers() + " ov)";
        }
        if (isTeamABatting(match, inningsNumber)) {
            match.setScoreTeamA(score);
        } else {
            match.setScoreTeamB(score);
        }
        if (inningsNumber == 1) {
            // Going back into the first innings cancels an early declaration.
            match.setLiveInnings(null);
        }
        matchRepo.save(match);

        // Record audit trail of correction
        correctionRepo.save(SportsScoringCorrection.builder()
                .match(match)
                .originalEventId(last.getId())
                .correctionType("UNDO_BALL")
                .reason("Undid delivery #" + last.getDeliveryNumber() + " in innings " + inningsNumber)
                .correctedBy(userId != null ? userId : last.getCreatedBy())
                .createdAt(LocalDateTime.now())
                .build());

        BallEventResponse response = toBallEventResponse(last);
        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(match.getId(), "UNDO_BALL", response);
        }
        return response;
    }

    /**
     * Reopens a completed cricket match back to LIVE without deleting deliveries so scorers
     * can resume feeding balls or correct earlier overs and re-complete cleanly.
     */
    @Transactional
    public void reopenMatch(Long matchId, Long userId, Long expectedVersion, Long fencingToken) {
        log.info("Reopening cricket match matchId={} userId={}", matchId, userId);
        SportsTournamentMatch match = lockMatch(matchId);
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, expectedVersion, fencingToken);
        }
        if (match.getStatus() == MatchStatus.CANCELLED || match.getStatus() == MatchStatus.ABANDONED) {
            throw new InvalidInputException("This match is " + match.getStatus().name() + " and cannot be reopened.");
        }
        if (match.getStatus() == MatchStatus.COMPLETED) {
            matchResultService.reopenForCorrection(match);
        }
        match.setStatus(MatchStatus.LIVE);
        match.setScoringPaused(false);
        match.setWinner(null);
        match.setWinnerName(null);
        match.setWinMargin(null);
        match.setResultType(null);
        List<SportsMatchBallEvent> inn1 = activeBalls(matchId, 1);
        List<SportsMatchBallEvent> inn2 = activeBalls(matchId, 2);
        if (!inn1.isEmpty()) {
            SportsMatchBallEvent last1 = inn1.get(inn1.size() - 1);
            String s1 = last1.getTotalRuns() + "/" + last1.getTotalWickets() + " (" + last1.getTotalOvers() + " ov)";
            if (isTeamABatting(match, 1)) match.setScoreTeamA(s1); else match.setScoreTeamB(s1);
        }
        if (!inn2.isEmpty()) {
            SportsMatchBallEvent last2 = inn2.get(inn2.size() - 1);
            String s2 = last2.getTotalRuns() + "/" + last2.getTotalWickets() + " (" + last2.getTotalOvers() + " ov)";
            if (isTeamABatting(match, 2)) match.setScoreTeamA(s2); else match.setScoreTeamB(s2);
        }
        matchRepo.save(match);
        correctionRepo.save(SportsScoringCorrection.builder()
                .match(match)
                .correctionType("REOPEN_MATCH")
                .reason("Reopened completed match to continue live scoring")
                .correctedBy(userId)
                .createdAt(LocalDateTime.now())
                .build());
        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(matchId, "MATCH_REOPENED", Map.of("matchId", matchId));
        }
    }

    @Transactional
    public void startInnings(Long matchId, Integer inningsNumber) {
        startInnings(matchId, inningsNumber, null, null, null);
    }

    @Transactional
    public void startInnings(Long matchId,
                             Integer inningsNumber,
                             Long userId,
                             Long expectedVersion,
                             Long fencingToken) {
        log.info("Starting innings matchId={} innings={} userId={}", matchId, inningsNumber, userId);
        int innings = inningsNumber != null ? inningsNumber : 1;
        validateInnings(innings);
        SportsTournamentMatch match = lockMatch(matchId);
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, expectedVersion, fencingToken);
        }
        requireOpenForScoring(match);
        if (innings == 2 && activeBalls(matchId, 1).isEmpty()) {
            throw new InvalidInputException("Score the first innings before starting the second.");
        }
        if (innings == 1 && !activeBalls(matchId, 2).isEmpty()) {
            throw new InvalidInputException("The second innings has already started.");
        }
        match.setLiveInnings(innings);
        if (match.getStatus() != MatchStatus.LIVE) {
            match.setStatus(MatchStatus.LIVE);
        }
        if (match.getStartedAt() == null) match.setStartedAt(LocalDateTime.now());
        matchRepo.save(match);
        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(matchId, "START_INNINGS", Map.of(
                    "matchId", matchId,
                    "inningsNumber", innings
            ));
        }
    }

    /** Pauses or resumes scoring for every device, not only the one the scorer is holding. */
    @Transactional
    public void setPaused(Long matchId, boolean paused, Long userId, Long fencingToken) {
        SportsTournamentMatch match = lockMatch(matchId);
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        if (concurrencySupport != null) {
            concurrencySupport.validateVersionAndLease(match, userId, null, fencingToken);
        }
        if (CLOSED_STATUSES.contains(match.getStatus())) {
            throw new InvalidInputException("This match is " + match.getStatus().name() + " and cannot be paused.");
        }
        match.setScoringPaused(paused);
        matchRepo.save(match);
        if (outboxRelay != null) {
            outboxRelay.enqueueAndSchedulePublish(matchId, paused ? "MATCH_PAUSED" : "MATCH_RESUMED",
                    Map.of("matchId", matchId));
        }
    }

    @Transactional(readOnly = true)
    public SportsLiveMatchStateResponse getMatchState(Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));

        List<SportsMatchBallEvent> allBalls = ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(matchId);
        List<SportsMatchBallEvent> inn1Balls = allBalls.stream().filter(b -> b.getInningsNumber() == 1).toList();
        List<SportsMatchBallEvent> inn2Balls = allBalls.stream().filter(b -> b.getInningsNumber() == 2).toList();

        int currentInnings = !inn2Balls.isEmpty() || Integer.valueOf(2).equals(match.getLiveInnings()) ? 2 : 1;
        MatchRules rules = rulesFor(match);
        List<SportsMatchBallEvent> currentBalls = currentInnings == 1 ? inn1Balls : inn2Balls;

        Long batsmanOnStrikeId = null;
        String batsmanOnStrikeName = null;
        Long batsmanNonStrikeId = null;
        String batsmanNonStrikeName = null;
        Long currentBowlerId = null;
        String currentBowlerName = null;

        if (!currentBalls.isEmpty()) {
            SportsMatchBallEvent lastBall = currentBalls.get(currentBalls.size() - 1);
            SportsAuctionPlayer striker = lastBall.getBatsman();
            SportsAuctionPlayer other = lastBall.getNonStriker();
            boolean overEnded = CricketScoringRules.isLegalDelivery(lastBall.getExtrasType())
                    && countLegalBalls(currentBalls) % rules.ballsPerOver() == 0;
            // The ball records who faced it. Who faces next depends on the runs run and
            // whether the over ended.
            if (ranOddRuns(lastBall) != overEnded) {
                SportsAuctionPlayer swap = striker;
                striker = other;
                other = swap;
            }
            if (Boolean.TRUE.equals(lastBall.getIsWicket())) {
                Long outId = idOf(lastBall.getDismissedPlayer() != null
                        ? lastBall.getDismissedPlayer() : lastBall.getBatsman());
                if (striker != null && Objects.equals(striker.getId(), outId)) striker = null;
                if (other != null && Objects.equals(other.getId(), outId)) other = null;
            }
            if (striker != null) {
                batsmanOnStrikeId = striker.getId();
                batsmanOnStrikeName = striker.getPlayerName();
            }
            if (other != null) {
                batsmanNonStrikeId = other.getId();
                batsmanNonStrikeName = other.getPlayerName();
            }
            currentBowlerId = lastBall.getBowler().getId();
            currentBowlerName = lastBall.getBowler().getPlayerName();
        }

        Integer target = null;
        if (currentInnings == 2 && !inn1Balls.isEmpty()) {
            target = inn1Balls.get(inn1Balls.size() - 1).getTotalRuns() + 1;
        }

        List<BallEventResponse> recentBalls = currentBalls.stream()
                .skip(Math.max(0, currentBalls.size() - 12))
                .map(this::toBallEventResponse).toList();

        SportsAuctionTeam teamInn1 = isTeamABatting(match, 1) ? match.getTeamA() : match.getTeamB();
        SportsAuctionTeam teamInn2 = isTeamABatting(match, 2) ? match.getTeamA() : match.getTeamB();

        return new SportsLiveMatchStateResponse(
                matchId,
                match.getStatus().name(),
                currentInnings,
                buildInningsState(inn1Balls, teamInn1, rules.ballsPerOver()),
                buildInningsState(inn2Balls, teamInn2, rules.ballsPerOver()),
                batsmanOnStrikeId, batsmanOnStrikeName,
                batsmanNonStrikeId, batsmanNonStrikeName,
                currentBowlerId, currentBowlerName,
                recentBalls,
                match.getTeamA() != null ? match.getTeamA().getTeamName() : "TBD",
                match.getTeamB() != null ? match.getTeamB().getTeamName() : "TBD",
                match.getTeamA() != null ? match.getTeamA().getColorHex() : "#555",
                match.getTeamB() != null ? match.getTeamB().getColorHex() : "#555",
                match.getTeamA() != null ? match.getTeamA().getId() : null,
                match.getTeamB() != null ? match.getTeamB().getId() : null,
                target,
                rules.overs(),
                rules.maxOversPerBowler() != null ? rules.maxOversPerBowler() : 4,
                rules.ballsPerOver(),
                match.getTossWinner() != null ? match.getTossWinner().getId() : null,
                match.getTossDecision(),
                match.getVersion(),
                match.getScorerFencingToken(),
                match.isScoringPaused(),
                match.getTeamA() != null ? match.getTeamA().getLogoUrl() : null,
                match.getTeamB() != null ? match.getTeamB().getLogoUrl() : null,
                AuctionCaptains.resolveCaptainName(match.getTeamA()),
                AuctionCaptains.resolveCaptainName(match.getTeamB())
        );
    }

    /**
     * Accurately determines whether Team A or Team B is batting in a given innings
     * based on toss winner and toss decision.
     */
    public boolean isTeamABatting(SportsTournamentMatch match, int inningsNumber) {
        return CricketMatchSides.isTeamABatting(match, inningsNumber);
    }

    private InningsState buildInningsState(List<SportsMatchBallEvent> balls, SportsAuctionTeam team, int ballsPerOver) {
        if (balls.isEmpty()) {
            return new InningsState(
                    team != null ? team.getId() : null,
                    team != null ? team.getTeamName() : "TBD",
                    0, 0, "0.0", "0.00",
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList()
            );
        }

        SportsMatchBallEvent last = balls.get(balls.size() - 1);
        int totalRuns = last.getTotalRuns();
        int totalWickets = last.getTotalWickets();
        String totalOvers = last.getTotalOvers();

        int legalBalls = countLegalBalls(balls);
        BigDecimal oversDecimal = legalBalls > 0
                ? new BigDecimal(legalBalls).divide(BigDecimal.valueOf(ballsPerOver), 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        String runRate = oversDecimal.compareTo(BigDecimal.ZERO) > 0
                ? new BigDecimal(totalRuns).divide(oversDecimal, 2, RoundingMode.HALF_UP).toPlainString()
                : "0.00";

        Map<Long, int[]> batterStats = new LinkedHashMap<>();
        Map<Long, String> batterNames = new LinkedHashMap<>();
        Map<Long, int[]> bowlerStats = new LinkedHashMap<>();
        Map<Long, String> bowlerNames = new LinkedHashMap<>();
        Map<Long, String> dismissals = new HashMap<>();

        for (SportsMatchBallEvent b : balls) {
            Long batId = b.getBatsman().getId();
            batterNames.putIfAbsent(batId, b.getBatsman().getPlayerName());
            int[] bs = batterStats.computeIfAbsent(batId, k -> new int[5]);
            bs[0] += b.getRunsScored();
            if (CricketScoringRules.isFacedByBatter(b.getExtrasType())) {
                bs[1]++;
            }
            if (Boolean.TRUE.equals(b.getIsBoundary()) && !Boolean.TRUE.equals(b.getIsSix())) bs[2]++;
            if (Boolean.TRUE.equals(b.getIsSix())) bs[3]++;

            if (Boolean.TRUE.equals(b.getIsWicket()) && b.getDismissedPlayer() != null) {
                Long dpId = b.getDismissedPlayer().getId();
                String dt = b.getDismissalType() != null ? b.getDismissalType().name().toLowerCase().replace("_", " ") : "out";
                dismissals.put(dpId, dt);
            }

            // Penalty runs are not a delivery, so no bowler is charged with them.
            if ("PENALTY".equals(b.getExtrasType())) continue;
            Long bowId = b.getBowler().getId();
            bowlerNames.putIfAbsent(bowId, b.getBowler().getPlayerName());
            int[] bw = bowlerStats.computeIfAbsent(bowId, k -> new int[5]);
            int conceded = CricketScoringRules.runsConceded(b.getRunsScored(), b.getExtrasType(), b.getExtrasRuns());
            boolean legal = CricketScoringRules.isLegalDelivery(b.getExtrasType());
            bw[0] += conceded;
            if (Boolean.TRUE.equals(b.getIsWicket()) && CricketScoringRules.isCreditedToBowler(b.getDismissalType())) bw[1]++;
            if (legal) bw[2]++;
            if (conceded == 0 && legal) bw[3]++;
        }

        List<BatterState> batterList = new ArrayList<>();
        for (var entry : batterStats.entrySet()) {
            Long pid = entry.getKey();
            int[] s = entry.getValue();
            String sr = s[1] > 0 ? new BigDecimal(s[0] * 100).divide(new BigDecimal(s[1]), 2, RoundingMode.HALF_UP).toPlainString() : "0.00";
            boolean isOut = dismissals.containsKey(pid);
            batterList.add(new BatterState(pid, batterNames.get(pid), s[0], s[1], s[2], s[3], sr, isOut, dismissals.get(pid)));
        }

        List<BowlerState> bowlerList = new ArrayList<>();
        for (var entry : bowlerStats.entrySet()) {
            Long pid = entry.getKey();
            int[] s = entry.getValue();
            int completedOvers = s[2] / ballsPerOver;
            int partialBalls = s[2] % ballsPerOver;
            String overs = completedOvers + "." + partialBalls;
            BigDecimal od = s[2] > 0 ? new BigDecimal(s[2]).divide(BigDecimal.valueOf(ballsPerOver), 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            String eco = od.compareTo(BigDecimal.ZERO) > 0 ? new BigDecimal(s[0]).divide(od, 2, RoundingMode.HALF_UP).toPlainString() : "0.00";
            bowlerList.add(new BowlerState(pid, bowlerNames.get(pid), overs, s[0], s[1], 0, eco, s[3]));
        }

        int activeOverZero = balls.get(balls.size() - 1).getOverNumber();
        List<String> currentOverBalls = new ArrayList<>();
        for (int i = balls.size() - 1; i >= 0; i--) {
            SportsMatchBallEvent b = balls.get(i);
            if (b.getOverNumber() != activeOverZero) break;
            currentOverBalls.add(0, formatBallShort(b));
        }

        return new InningsState(
                team != null ? team.getId() : null,
                team != null ? team.getTeamName() : "TBD",
                totalRuns, totalWickets, totalOvers, runRate,
                batterList, bowlerList, currentOverBalls
        );
    }

    private String formatBallShort(SportsMatchBallEvent b) {
        if (Boolean.TRUE.equals(b.getIsWicket())) return "W";
        if (b.getExtrasType() != null) {
            return switch (b.getExtrasType()) {
                case "WIDE" -> b.getExtrasRuns() + "wd";
                case "NO_BALL" -> b.getExtrasRuns() + "nb";
                case "BYE" -> b.getExtrasRuns() + "b";
                case "LEG_BYE" -> b.getExtrasRuns() + "lb";
                default -> String.valueOf(b.getRunsScored());
            };
        }
        if (Boolean.TRUE.equals(b.getIsSix())) return "6";
        if (Boolean.TRUE.equals(b.getIsBoundary())) return "4";
        return String.valueOf(b.getRunsScored());
    }

    private int countLegalBalls(List<SportsMatchBallEvent> balls) {
        return (int) balls.stream().filter(b -> CricketScoringRules.isLegalDelivery(b.getExtrasType())).count();
    }

    private SportsTournamentMatch lockMatch(Long matchId) {
        return concurrencySupport != null
                ? concurrencySupport.lockOrFindMatch(matchId)
                : matchRepo.findById(matchId)
                        .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
    }

    private List<SportsMatchBallEvent> activeBalls(Long matchId, int inningsNumber) {
        return ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(matchId, inningsNumber);
    }

    private static Long idOf(SportsAuctionPlayer player) {
        return player != null ? player.getId() : null;
    }

    /** Field checks. The socket entry point does no bean validation, so they are repeated here. */
    private void validateRequest(BallEventRequest req) {
        if (req.matchId() == null) throw new InvalidInputException("matchId is required.");
        validateBallPayload(
                req.inningsNumber(), req.runsScored(), req.extrasRuns(), req.extrasType(),
                req.isWicket(), req.dismissalType(), req.dismissedPlayerId());
    }

    private void validateBallPayload(Integer inningsNumber,
                                     Integer runsScored,
                                     Integer extrasRuns,
                                     String extras,
                                     Boolean isWicket,
                                     String dismissalType,
                                     Long dismissedPlayerId) {
        validateInnings(inningsNumber);
        requireRange("runsScored", runsScored);
        requireRange("extrasRuns", extrasRuns);
        if (extras != null && !CricketScoringRules.EXTRAS_TYPES.contains(extras)) {
            throw new InvalidInputException("Unknown extras type: " + extras);
        }
        boolean offTheBat = extras == null || "NO_BALL".equals(extras);
        if (!offTheBat && runsScored != null && runsScored > 0) {
            throw new InvalidInputException("The batter cannot score runs off a " + extras + ".");
        }

        boolean wicket = Boolean.TRUE.equals(isWicket);
        if (!wicket && (dismissalType != null || dismissedPlayerId != null)) {
            throw new InvalidInputException("Dismissal details were sent for a ball that is not a wicket.");
        }
        DismissalType dismissal = null;
        if (dismissalType != null) {
            try {
                dismissal = DismissalType.valueOf(dismissalType);
            } catch (IllegalArgumentException e) {
                throw new InvalidInputException("Unknown dismissal type: " + dismissalType);
            }
        }
        if (!wicket) return;
        if ("PENALTY".equals(extras)) {
            throw new InvalidInputException("A wicket cannot fall on penalty runs.");
        }
        boolean retired = dismissal == DismissalType.RETIRED_HURT || dismissal == DismissalType.RETIRED_OUT;
        if (dismissal != null && !retired) {
            boolean allowed = switch (extras == null ? "" : extras) {
                case "WIDE" -> dismissal == DismissalType.RUN_OUT || dismissal == DismissalType.STUMPED
                        || dismissal == DismissalType.HIT_WICKET;
                case "NO_BALL" -> dismissal == DismissalType.RUN_OUT;
                default -> true;
            };
            if (!allowed) {
                throw new InvalidInputException("A batter cannot be out " + dismissal.name() + " off a " + extras + ".");
            }
        }
    }

    private static void validateInnings(Integer inningsNumber) {
        if (inningsNumber == null || inningsNumber < 1 || inningsNumber > 2) {
            throw new InvalidInputException("inningsNumber must be 1 or 2.");
        }
    }

    private static void requireRange(String field, Integer value) {
        if (value != null && (value < 0 || value > 12)) {
            throw new InvalidInputException(field + " must be between 0 and 12.");
        }
    }

    private void requireOpenForScoring(SportsTournamentMatch match) {
        if (match.getStatus() == MatchStatus.COMPLETED) {
            throw new InvalidInputException("This match is completed. Undo the last ball to reopen it.");
        }
        if (CLOSED_STATUSES.contains(match.getStatus())) {
            throw new InvalidInputException("This match is " + match.getStatus().name() + " and cannot be scored.");
        }
        if (match.isScoringPaused()) {
            throw new InvalidInputException("Scoring is paused. Resume the match first.");
        }
    }

    private void requireInningsOpen(SportsTournamentMatch match, int inningsNumber,
                                    List<SportsMatchBallEvent> balls, MatchRules rules) {
        if (inningsNumber == 1) {
            if (Integer.valueOf(2).equals(match.getLiveInnings()) || !activeBalls(match.getId(), 2).isEmpty()) {
                throw new InvalidInputException("The first innings is closed.");
            }
        } else if (balls.isEmpty()) {
            List<SportsMatchBallEvent> first = activeBalls(match.getId(), 1);
            boolean firstClosed = !first.isEmpty()
                    && (Integer.valueOf(2).equals(match.getLiveInnings())
                        || isAllBowled(countLegalBalls(first), first.get(first.size() - 1).getTotalWickets(), rules));
            if (!firstClosed) {
                throw new InvalidInputException("The first innings is still in progress.");
            }
        }
        if (!balls.isEmpty()
                && isAllBowled(countLegalBalls(balls), balls.get(balls.size() - 1).getTotalWickets(), rules)) {
            throw new InvalidInputException("This innings is over.");
        }
    }

    private static boolean isAllBowled(int legalBalls, int wickets, MatchRules rules) {
        return legalBalls >= rules.overs() * rules.ballsPerOver() || wickets >= 10;
    }

    /**
     * The player named in the request, who must belong to this community and, when already
     * assigned to a team, to the side doing that job in this innings.
     */
    private SportsAuctionPlayer requestedPlayer(Long playerId, SportsTournamentMatch match,
                                                SportsAuctionTeam side, String role) {
        if (playerId == null || playerId <= 0) return null;
        SportsAuctionPlayer player = playerRepo.findById(playerId)
                .orElseThrow(() -> new InvalidInputException(role + " was not found."));
        boolean otherCommunity = player.getCommunity() != null && match.getCommunity() != null
                && !Objects.equals(player.getCommunity().getId(), match.getCommunity().getId());
        boolean otherTeam = player.getAssignedTeam() != null && side != null
                && !Objects.equals(player.getAssignedTeam().getId(), side.getId());
        if (otherCommunity || otherTeam) {
            throw new InvalidInputException(role + " is not in the "
                    + (side != null ? side.getTeamName() : "expected") + " squad.");
        }
        return player;
    }

    /** Scoring without picking players ("fast mode") still needs someone to record against. */
    private SportsAuctionPlayer fallbackPlayer(SportsTournamentMatch match, SportsAuctionTeam team,
                                               int preferredIndex, String role, String sideName) {
        if (team != null && team.getConfig() != null) {
            List<SportsAuctionPlayer> squad = playerRepo.findByConfigId(team.getConfig().getId()).stream()
                    .filter(p -> p.getAssignedTeam() != null && Objects.equals(p.getAssignedTeam().getId(), team.getId()))
                    .toList();
            if (!squad.isEmpty()) return squad.get(Math.min(preferredIndex, squad.size() - 1));
        }
        return playerRepo.save(SportsAuctionPlayer.builder()
                .config(team != null ? team.getConfig() : null)
                .community(match.getCommunity())
                .category("GENERAL")
                .playerName(role + " (" + (team != null ? team.getTeamName() : sideName) + ")")
                .status(SportsAuctionPlayer.PlayerStatus.SOLD)
                // Required columns; a stand-in was never up for auction.
                .basePrice(0)
                .queueOrder(0)
                .assignedTeam(team)
                .build());
    }

    private void requireBowlerHasOversLeft(List<SportsMatchBallEvent> balls, SportsAuctionPlayer bowler,
                                           MatchRules rules, boolean legalDelivery) {
        if (rules.maxOversPerBowler() == null || !legalDelivery || bowler.getId() == null) return;
        long bowled = balls.stream()
                .filter(b -> CricketScoringRules.isLegalDelivery(b.getExtrasType()))
                .filter(b -> Objects.equals(b.getBowler().getId(), bowler.getId()))
                .count();
        if (bowled >= (long) rules.maxOversPerBowler() * rules.ballsPerOver()) {
            throw new InvalidInputException(bowler.getPlayerName() + " has already bowled the maximum "
                    + rules.maxOversPerBowler() + " overs.");
        }
    }

    private static boolean ranOddRuns(SportsMatchBallEvent ball) {
        String extras = ball.getExtrasType();
        int extraRuns = ball.getExtrasRuns() != null ? ball.getExtrasRuns() : 0;
        int ran;
        if ("BYE".equals(extras) || "LEG_BYE".equals(extras)) {
            ran = extraRuns;
        } else if ("WIDE".equals(extras)) {
            ran = Math.max(0, extraRuns - 1);
        } else if ("PENALTY".equals(extras)) {
            ran = 0;
        } else {
            ran = ball.getRunsScored() != null ? ball.getRunsScored() : 0;
        }
        return ran % 2 == 1;
    }

    private void notifyResult(Long matchId) {
        if (resultNotifier == null) return;
        try {
            resultNotifier.notifyMatchResult(matchId);
        } catch (Exception ex) {
            log.warn("Failed to notify live match completion: {}", ex.getMessage());
        }
    }

    /** {@code maxOversPerBowler} is null unless someone has set a limit, and only then is it enforced. */
    private record MatchRules(int overs, int ballsPerOver, Integer maxOversPerBowler) {}

    private MatchRules rulesFor(SportsTournamentMatch match) {
        int overs = 20;
        int ballsPerOver = 6;
        Integer maxOversPerBowler = null;
        if (match.getConfig() != null && scoringConfigRepo != null) {
            Optional<SportsScoringConfig> scOpt = scoringConfigRepo.findByConfigId(match.getConfig().getId());
            if (scOpt.isPresent()) {
                SportsScoringConfig sc = scOpt.get();
                if (sc.getOversPerInnings() != null && sc.getOversPerInnings() > 0) overs = sc.getOversPerInnings();
                if (sc.getMaxOversPerBowler() != null && sc.getMaxOversPerBowler() > 0) maxOversPerBowler = sc.getMaxOversPerBowler();
                if (sc.getBallsPerOver() != null && sc.getBallsPerOver() > 0) ballsPerOver = sc.getBallsPerOver();
            }
        }
        if (match.getMatchConfigOverrideJson() != null && !match.getMatchConfigOverrideJson().isBlank()) {
            try {
                Map<?, ?> override = objectMapper.readValue(match.getMatchConfigOverrideJson(), Map.class);
                if (override.get("oversPerInnings") instanceof Number n && n.intValue() > 0) overs = n.intValue();
                if (override.get("maxOversPerBowler") instanceof Number n && n.intValue() > 0) maxOversPerBowler = n.intValue();
                if (override.get("ballsPerOver") instanceof Number n && n.intValue() > 0) ballsPerOver = n.intValue();
            } catch (Exception e) {
                log.warn("Ignoring unreadable match config override for matchId={}", match.getId());
            }
        }
        return new MatchRules(overs, ballsPerOver, maxOversPerBowler);
    }

    @Transactional(readOnly = true)
    public List<BallEventResponse> getBallEvents(Long matchId, Integer inningsNumber) {
        log.info("Fetching ball events matchId={} innings={}", matchId, inningsNumber);
        List<SportsMatchBallEvent> balls = inningsNumber != null
                ? ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(matchId, inningsNumber)
                : ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(matchId);
        return balls.stream().map(this::toBallEventResponse).toList();
    }

    private BallEventResponse toBallEventResponse(SportsMatchBallEvent e) {
        return new BallEventResponse(
                e.getId(), e.getMatch().getId(),
                e.getInningsNumber(), e.getOverNumber(), e.getBallNumber(), e.getDeliveryNumber(),
                e.getRunsScored(), e.getIsBoundary(), e.getIsSix(),
                e.getExtrasType(), e.getExtrasRuns(),
                e.getIsWicket(),
                e.getDismissalType() != null ? e.getDismissalType().name() : null,
                e.getDismissedPlayer() != null ? e.getDismissedPlayer().getId() : null,
                e.getDismissedPlayer() != null ? e.getDismissedPlayer().getPlayerName() : null,
                e.getFielder() != null ? e.getFielder().getId() : null,
                e.getFielder() != null ? e.getFielder().getPlayerName() : null,
                e.getBatsman().getId(), e.getBatsman().getPlayerName(),
                e.getNonStriker() != null ? e.getNonStriker().getId() : null,
                e.getNonStriker() != null ? e.getNonStriker().getPlayerName() : null,
                e.getBowler().getId(), e.getBowler().getPlayerName(),
                e.getTotalRuns(), e.getTotalWickets(), e.getTotalOvers(),
                e.getCommentary(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null
        );
    }
}
