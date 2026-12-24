package com.manacommunity.api.sports.scheduler;
import com.manacommunity.api.sports.dto.SportsMatchDetailResponse.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.model.DismissalType;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.ResultType;


import com.manacommunity.api.sports.dto.SportsMatchDetailResponse;
import com.manacommunity.api.sports.dto.SportsMatchResultDetailRequest;
import com.manacommunity.api.sports.dto.SportsMatchResultRequest;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsMatchResultService {

    private static final Pattern CRICKET_SCORE_SUMMARY = Pattern.compile(
            "^\\s*(\\d+)\\s*/\\s*(\\d+)(?:\\s*\\(\\s*(\\d+(?:\\.\\d+)?)\\s*(?:ov(?:ers?)?)?\\s*\\))?.*$",
            Pattern.CASE_INSENSITIVE
    );

    private final SportsTournamentMatchRepository matchRepo;
    private final SportsMatchResultRepository resultRepo;
    private final SportsMatchInningsRepository inningsRepo;
    private final SportsBattingPerformanceRepository battingRepo;
    private final SportsBowlingPerformanceRepository bowlingRepo;
    private final SportsPlayerTournamentStatsRepository statsRepo;
    private final SportsAuctionTeamRepository teamRepo;
    private final SportsAuctionPlayerRepository playerRepo;
    private final SportsBracketGenerator bracketGenerator;
    private final SportsTournamentConfigRepository configRepo;
    private final SportsMatchBallEventRepository ballRepo;
    private final SportsScoringConfigRepository scoringConfigRepo;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper = new com.fasterxml.jackson.databind.ObjectMapper();

    /** Results that nobody wins. */
    private static final Set<ResultType> DRAWN_RESULTS = EnumSet.of(
            ResultType.TIE, ResultType.DRAW, ResultType.NO_RESULT, ResultType.ABANDONED);

    private static final Set<MatchStatus> NO_TOSS_STATUSES = EnumSet.of(
            MatchStatus.COMPLETED, MatchStatus.ABANDONED, MatchStatus.NO_RESULT, MatchStatus.CANCELLED,
            MatchStatus.FORFEITED, MatchStatus.WALKOVER, MatchStatus.BYE, MatchStatus.AUTO_ADVANCED);

    @Transactional
    public SportsMatchDetailResponse recordToss(Long matchId, SportsMatchTossRequest req) {
        return recordToss(matchId, req, null);
    }

    @Transactional
    public SportsMatchDetailResponse recordToss(Long matchId, SportsMatchTossRequest req, Long userId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        requireTossCanChange(match, userId);
        SportsAuctionTeam tossWinner = teamRepo.findById(req.tossWinnerTeamId())
            .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", req.tossWinnerTeamId()));
        boolean isParticipant = (match.getTeamA() != null && match.getTeamA().getId().equals(tossWinner.getId()))
            || (match.getTeamB() != null && match.getTeamB().getId().equals(tossWinner.getId()));
        if (!isParticipant) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Toss winner must be one of the match teams");
        }

        String decision = req.tossDecision().toUpperCase(Locale.ROOT);
        match.setTossWinner(tossWinner);
        match.setTossDecision(decision);
        if (match.getStatus() == MatchStatus.SCHEDULED || match.getStatus() == MatchStatus.PUBLISHED) {
            match.setStatus(MatchStatus.LIVE);
            if (match.getStartedAt() == null) match.setStartedAt(java.time.LocalDateTime.now());
        }
        matchRepo.save(match);

        SportsMatchResult result = resultRepo.findByMatchId(matchId)
            .orElseGet(() -> SportsMatchResult.builder().match(match).build());
        result.setTossWinner(tossWinner);
        result.setTossDecision(decision);
        resultRepo.save(result);
        return getMatchDetail(matchId);
    }

    @Transactional
    public SportsMatchDetailResponse recordDetailedResult(SportsMatchResultDetailRequest req) {
        log.info("Recording detailed match result matchId={} winnerTeamId={}", req.matchId(), req.winnerTeamId());
        SportsTournamentMatch match = matchRepo.findById(req.matchId())
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", req.matchId()));
        if (match.getStatus() == MatchStatus.CANCELLED) {
            throw new InvalidInputException("A cancelled match cannot be given a result.");
        }

        // A result sent without a scorecard takes it from scored balls or explicit overridden score strings.
        int bpo = ballsPerOver(match);
        ParsedCricketScore parsedA = parseCricketScoreSummary(req.scoreTeamA(), bpo);
        ParsedCricketScore parsedB = parseCricketScoreSummary(req.scoreTeamB(), bpo);
        List<SportsMatchResultDetailRequest.InningsRequest> innings = req.innings();
        if (innings == null || innings.isEmpty()) {
            List<SportsMatchBallEvent> balls = ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(match.getId());
            if (!balls.isEmpty()) {
                innings = reconcileOverriddenInnings(
                        match, SportsScorecardBuilder.build(match, balls, bpo), parsedA, parsedB, bpo);
            } else if (parsedA != null && parsedB != null
                    && match.getTeamA() != null && match.getTeamB() != null
                    && parsedA.wickets() <= 10 && parsedB.wickets() <= 10) {
                innings = buildSummaryInningsFromOverrides(match, parsedA, parsedB);
            }
        }
        ResultType resultType = validateResult(match, req, innings);

        Integer runsTeamA = req.runsTeamA();
        Integer runsTeamB = req.runsTeamB();
        String oversTeamAStr = null;
        String oversTeamBStr = null;
        if (innings != null) {
            for (var inn : innings) {
                if (match.getTeamA() != null && match.getTeamA().getId().equals(inn.battingTeamId())) {
                    if (oversTeamAStr == null) oversTeamAStr = normalizeCricketOvers(inn.totalOvers(), bpo);
                    if (runsTeamA == null) runsTeamA = inn.totalRuns();
                } else if (match.getTeamB() != null && match.getTeamB().getId().equals(inn.battingTeamId())) {
                    if (oversTeamBStr == null) oversTeamBStr = normalizeCricketOvers(inn.totalOvers(), bpo);
                    if (runsTeamB == null) runsTeamB = inn.totalRuns();
                }
            }
        }
        if (oversTeamAStr == null && parsedA != null) oversTeamAStr = parsedA.overs();
        if (oversTeamBStr == null && parsedB != null) oversTeamBStr = parsedB.overs();
        if (runsTeamA == null && parsedA != null) runsTeamA = parsedA.runs();
        if (runsTeamB == null && parsedB != null) runsTeamB = parsedB.runs();

        // Re-recording a finished match: take its old figures out of the net run rate first.
        if (match.getStatus() == MatchStatus.COMPLETED) {
            resultRepo.findByMatchId(match.getId()).ifPresent(previous -> removeNetRunRate(req.matchId(), previous));
        }

        // 1. Apply basic result via existing bracket advancement logic
        SportsMatchResultRequest basicReq = new SportsMatchResultRequest(
            req.matchId(), req.winnerTeamId(),
            firstPresent(req.scoreTeamA(), match.getScoreTeamA()),
            firstPresent(req.scoreTeamB(), match.getScoreTeamB()),
            req.matchNotes(),
            runsTeamA, runsTeamB, req.oversTeamA(), req.oversTeamB(),
            req.winnerName(), req.winnerSide(), req.tossWinnerTeamId(), req.tossDecision(),
            oversTeamAStr, oversTeamBStr, req.preserveDownstream()
        );

        bracketGenerator.applyResult(basicReq);
        match = matchRepo.findById(req.matchId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", req.matchId()));

        String winMargin = req.winMargin();
        if ((winMargin == null || winMargin.isBlank()) && innings != null && !innings.isEmpty()) {
            winMargin = describeMargin(match, resultType, req.winnerTeamId(), innings);
        }
        if ((winMargin == null || winMargin.isBlank()) && resultType == ResultType.TIE) {
            winMargin = "Match Tied";
        }

        // 2. Set structured result fields on SportsTournamentMatch
        if (resultType != null) {
            match.setResultType(resultType);
        }
        match.setWinMargin(winMargin);
        match.setMatchSummary(req.matchSummary());
        match.setUmpires(req.umpires());

        if (req.tossWinnerTeamId() != null) {
            match.setTossWinner(teamRepo.findById(req.tossWinnerTeamId()).orElse(null));
            if (req.tossDecision() != null) match.setTossDecision(req.tossDecision());
        }
        if (req.manOfMatchPlayerId() != null) {
            match.setManOfMatch(playerRepo.findById(req.manOfMatchPlayerId()).orElse(null));
        }
        matchRepo.save(match);

        // 3. Save detailed SportsMatchResult entity
        final SportsTournamentMatch finalMatch = match;
        SportsMatchResult result = resultRepo.findByMatchId(match.getId())
            .orElseGet(() -> SportsMatchResult.builder().match(finalMatch).build());
        result.setResultType(resultType != null ? resultType : ResultType.WIN);
        result.setWinMargin(winMargin);
        result.setMatchSummary(req.matchSummary());
        result.setUmpires(req.umpires());
        if (req.tossWinnerTeamId() != null)
            result.setTossWinner(teamRepo.findById(req.tossWinnerTeamId()).orElse(null));
        if (req.tossDecision() != null)
            result.setTossDecision(req.tossDecision());
        if (req.manOfMatchPlayerId() != null)
            result.setManOfMatch(playerRepo.findById(req.manOfMatchPlayerId()).orElse(null));
        if (req.bestBatterPlayerId() != null)
            result.setBestBatter(playerRepo.findById(req.bestBatterPlayerId()).orElse(null));
        if (req.bestBowlerPlayerId() != null)
            result.setBestBowler(playerRepo.findById(req.bestBowlerPlayerId()).orElse(null));
        resultRepo.save(result);

        // 4. Save innings + batting/bowling performances
        Set<Long> replacedPlayers = Set.of();
        if (innings != null && !innings.isEmpty()) {
            replacedPlayers = playersIn(result);
            saveInnings(result, innings);
        }

        // 5. Recalculate player tournament stats
        Long configId = match.getConfig().getId();
        recalculatePlayerStats(configId, match);
        replacedPlayers.forEach(playerId -> recalculateSinglePlayer(configId, playerId));

        return getMatchDetail(match.getId());
    }

    /** Ends a match from its scored balls: winner, margin, scorecard, statistics and bracket. */
    @Transactional
    public void completeFromLiveScoring(Long matchId, int ballsPerOver) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        List<SportsMatchResultDetailRequest.InningsRequest> innings = SportsScorecardBuilder.build(
                match, ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(matchId), ballsPerOver);
        if (innings.size() < 2) {
            throw new InvalidInputException("Both teams and both innings are needed to complete the match.");
        }
        var first = innings.get(0);
        var second = innings.get(1);
        Long winnerTeamId = second.totalRuns() > first.totalRuns() ? second.battingTeamId()
                : second.totalRuns() < first.totalRuns() ? first.battingTeamId() : null;

        recordDetailedResult(new SportsMatchResultDetailRequest(
                matchId, winnerTeamId, winnerTeamId != null ? ResultType.WIN.name() : ResultType.TIE.name(),
                match.getScoreTeamA(), match.getScoreTeamB(), null, match.getMatchNotes(), match.getMatchSummary(),
                match.getTossWinner() != null ? match.getTossWinner().getId() : null, match.getTossDecision(),
                null, null, null, match.getUmpires(), null, null, null, null, innings, null, null));
    }

    /**
     * Takes back a completed result before its last ball is undone. Refuses when a later
     * match that depends on it has already started.
     */
    @Transactional
    public void reopenForCorrection(SportsTournamentMatch match) {
        SportsMatchResult result = resultRepo.findByMatchId(match.getId()).orElse(null);
        if (result != null) {
            removeNetRunRate(match.getId(), result);
        }
        bracketGenerator.revertResult(match);
        deleteResultAndRefreshPlayerStats(match, result);
    }

    /**
     * Reverts statistics, NRR, and scorecard before editing a delivery on a completed match without
     * immediately clearing downstream bracket slots so winner-preserving corrections stay permitted
     * even after subsequent rounds start or finish.
     */
    @Transactional
    public void reopenForScoreAdjustment(SportsTournamentMatch match) {
        SportsMatchResult result = resultRepo.findByMatchId(match.getId()).orElse(null);
        if (result != null) {
            removeNetRunRate(match.getId(), result);
        }
        bracketGenerator.revertStandingAndResultOnly(match);
        deleteResultAndRefreshPlayerStats(match, result);
    }

    @Transactional
    public void clearDownstreamAdvancement(SportsTournamentMatch match) {
        bracketGenerator.clearDownstreamAdvancement(match);
    }

    private void deleteResultAndRefreshPlayerStats(SportsTournamentMatch match, SportsMatchResult result) {
        if (result == null) return;

        Set<Long> players = playersIn(result);
        if (result.getManOfMatch() != null) players.add(result.getManOfMatch().getId());
        deleteInnings(result);
        resultRepo.delete(result);
        resultRepo.flush();
        players.forEach(playerId -> recalculateSinglePlayer(match.getConfig().getId(), playerId));
    }

    private void removeNetRunRate(Long matchId, SportsMatchResult result) {
        SportsTournamentMatch match = matchRepo.findById(matchId).orElse(null);
        if (match == null || match.getGroup() == null || match.getTeamA() == null || match.getTeamB() == null
                || result.getId() == null) {
            return;
        }
        List<SportsMatchInnings> innings = inningsRepo.findByMatchResultIdOrderByInningsNumber(result.getId());
        if (innings.isEmpty()) return;
        int runsA = 0, ballsA = 0, runsB = 0, ballsB = 0;
        for (SportsMatchInnings inn : innings) {
            int balls = com.manacommunity.api.sports.util.CricketOversUtils
                    .bigDecimalNotationToBalls(inn.getTotalOvers());
            if (match.getTeamA().getId().equals(inn.getBattingTeam().getId())) {
                runsA = inn.getTotalRuns();
                ballsA = balls;
            } else {
                runsB = inn.getTotalRuns();
                ballsB = balls;
            }
        }
        bracketGenerator.removeFromNetRunRate(match, runsA, ballsA, runsB, ballsB);
    }

    private ResultType validateResult(SportsTournamentMatch match, SportsMatchResultDetailRequest req,
                                      List<SportsMatchResultDetailRequest.InningsRequest> innings) {
        ResultType type = null;
        if (req.resultType() != null) {
            try {
                type = ResultType.valueOf(req.resultType());
            } catch (IllegalArgumentException e) {
                throw new InvalidInputException("Unknown result type: " + req.resultType());
            }
        }
        boolean named = req.winnerName() != null && !req.winnerName().isBlank();
        boolean sided = req.winnerSide() != null && !req.winnerSide().isBlank();
        if (type != null && DRAWN_RESULTS.contains(type) && (req.winnerTeamId() != null || named)) {
            throw new InvalidInputException("A " + type.name() + " result cannot have a winner.");
        }
        if (type == ResultType.WIN && req.winnerTeamId() == null && !named && !sided) {
            throw new InvalidInputException("A win needs a winner.");
        }
        requireParticipant(match, req.winnerTeamId(), "Winner");
        requireParticipant(match, req.tossWinnerTeamId(), "Toss winner");
        if (innings != null) {
            for (var inn : innings) {
                requireParticipant(match, inn.battingTeamId(), "Batting team");
                requireParticipant(match, inn.bowlingTeamId(), "Bowling team");
                if (Objects.equals(inn.battingTeamId(), inn.bowlingTeamId())) {
                    throw new InvalidInputException("A team cannot bat against itself.");
                }
                if (inn.inningsNumber() < 1 || inn.totalRuns() < 0
                        || inn.totalWickets() < 0 || inn.totalWickets() > 10) {
                    throw new InvalidInputException("Innings figures are out of range.");
                }
            }
        }
        return type;
    }

    /** Skipped while either side of the match is still a placeholder. */
    private void requireParticipant(SportsTournamentMatch match, Long teamId, String role) {
        if (teamId == null || match.getTeamA() == null || match.getTeamB() == null) return;
        if (!teamId.equals(match.getTeamA().getId()) && !teamId.equals(match.getTeamB().getId())) {
            throw new InvalidInputException(role + " must be one of the match teams.");
        }
    }

    private void requireTossCanChange(SportsTournamentMatch match, Long userId) {
        if (NO_TOSS_STATUSES.contains(match.getStatus())) {
            throw new InvalidInputException("The toss cannot change on a " + match.getStatus().name() + " match.");
        }
        if (!ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(match.getId()).isEmpty()) {
            throw new InvalidInputException("The toss cannot change once balls have been scored.");
        }
        if (userId != null && match.getScorerUserId() != null && !userId.equals(match.getScorerUserId())
                && match.getScorerLeaseExpiresAt() != null
                && match.getScorerLeaseExpiresAt().isAfter(java.time.LocalDateTime.now())) {
            throw new org.springframework.dao.OptimisticLockingFailureException(
                    "Another scorer is scoring this match.");
        }
    }

    /** "Sharks won by 12 runs" and the like, from the two innings. Null when it cannot be told. */
    private String describeMargin(SportsTournamentMatch match, ResultType type, Long winnerTeamId,
                                  List<SportsMatchResultDetailRequest.InningsRequest> innings) {
        if (type == ResultType.TIE) return "Match Tied";
        if (winnerTeamId == null || innings.size() < 2) return null;
        if (type != null && type != ResultType.WIN) return null;
        var first = innings.get(0);
        var second = innings.get(1);
        SportsAuctionTeam winner = match.getTeamA() != null && winnerTeamId.equals(match.getTeamA().getId())
                ? match.getTeamA() : match.getTeamB();
        if (winner == null) return null;
        if (winnerTeamId.equals(second.battingTeamId()) && second.totalRuns() > first.totalRuns()) {
            int wickets = 10 - second.totalWickets();
            return winner.getTeamName() + " won by " + wickets + (wickets == 1 ? " wicket" : " wickets");
        }
        if (winnerTeamId.equals(first.battingTeamId()) && first.totalRuns() > second.totalRuns()) {
            int runs = first.totalRuns() - second.totalRuns();
            return winner.getTeamName() + " won by " + runs + (runs == 1 ? " run" : " runs");
        }
        return null;
    }

    private int ballsPerOver(SportsTournamentMatch match) {
        if (match.getConfig() == null) return 6;
        return scoringConfigRepo.findByConfigId(match.getConfig().getId())
                .map(SportsScoringConfig::getBallsPerOver)
                .filter(n -> n > 0)
                .orElse(6);
    }

    private static String firstPresent(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    private record ParsedCricketScore(int runs, int wickets, String overs) {}

    private static String normalizeCricketOvers(String rawOvers, int ballsPerOver) {
        if (rawOvers == null || rawOvers.isBlank()) return "0.0";
        String trimmed = rawOvers.trim();
        int bpo = ballsPerOver > 0 ? ballsPerOver : 6;
        String[] parts = trimmed.split("\\.");
        if (parts.length > 2) return trimmed;
        try {
            int completed = Integer.parseInt(parts[0]);
            int balls = parts.length == 2 && !parts[1].isEmpty() ? Integer.parseInt(parts[1]) : 0;
            if (completed < 0 || balls < 0) return trimmed;
            int totalBalls = completed * bpo + balls;
            return (totalBalls / 6) + "." + (totalBalls % 6);
        } catch (NumberFormatException ignored) {
            return trimmed;
        }
    }

    private static ParsedCricketScore parseCricketScoreSummary(String scoreText, int ballsPerOver) {
        if (scoreText == null || scoreText.isBlank()) return null;
        Matcher m = CRICKET_SCORE_SUMMARY.matcher(scoreText);
        if (!m.matches()) return null;
        int runs = Integer.parseInt(m.group(1));
        int wickets = Integer.parseInt(m.group(2));
        String overs = m.group(3) != null ? normalizeCricketOvers(m.group(3), ballsPerOver) : "0.0";
        return new ParsedCricketScore(runs, wickets, overs);
    }

    private List<SportsMatchResultDetailRequest.InningsRequest> reconcileOverriddenInnings(
            SportsTournamentMatch match,
            List<SportsMatchResultDetailRequest.InningsRequest> built,
            ParsedCricketScore parsedA,
            ParsedCricketScore parsedB,
            int ballsPerOver) {
        if (built == null || built.isEmpty()) return built;
        List<SportsMatchResultDetailRequest.InningsRequest> result = new ArrayList<>(built.size());
        Long teamAId = match.getTeamA() != null ? match.getTeamA().getId() : null;
        Long teamBId = match.getTeamB() != null ? match.getTeamB().getId() : null;
        for (var inn : built) {
            ParsedCricketScore override = Objects.equals(inn.battingTeamId(), teamAId) ? parsedA
                    : Objects.equals(inn.battingTeamId(), teamBId) ? parsedB : null;
            String normalizedBuiltOvers = normalizeCricketOvers(inn.totalOvers(), ballsPerOver);
            if (override != null && override.wickets() <= 10 && (
                    override.runs() != inn.totalRuns()
                            || override.wickets() != inn.totalWickets()
                            || !Objects.equals(override.overs(), normalizedBuiltOvers))) {
                result.add(new SportsMatchResultDetailRequest.InningsRequest(
                        inn.inningsNumber(), inn.battingTeamId(), inn.bowlingTeamId(),
                        override.runs(), override.wickets(), override.overs(),
                        inn.extras(), inn.extrasDetail(), inn.target(),
                        inn.batting(), inn.bowling(), inn.fallOfWickets()));
            } else {
                result.add(inn);
            }
        }
        return result;
    }

    private List<SportsMatchResultDetailRequest.InningsRequest> buildSummaryInningsFromOverrides(
            SportsTournamentMatch match,
            ParsedCricketScore parsedA,
            ParsedCricketScore parsedB) {
        boolean teamABatsFirst = CricketMatchSides.isTeamABatting(match, 1);
        Long team1BatId = teamABatsFirst ? match.getTeamA().getId() : match.getTeamB().getId();
        Long team1BowlId = teamABatsFirst ? match.getTeamB().getId() : match.getTeamA().getId();
        ParsedCricketScore firstScore = teamABatsFirst ? parsedA : parsedB;
        ParsedCricketScore secondScore = teamABatsFirst ? parsedB : parsedA;
        return List.of(
                new SportsMatchResultDetailRequest.InningsRequest(
                        1, team1BatId, team1BowlId,
                        firstScore.runs(), firstScore.wickets(), firstScore.overs(),
                        0, null, null, List.of(), List.of(), null),
                new SportsMatchResultDetailRequest.InningsRequest(
                        2, team1BowlId, team1BatId,
                        secondScore.runs(), secondScore.wickets(), secondScore.overs(),
                        0, null, firstScore.runs() + 1, List.of(), List.of(), null)
        );
    }

    /** Everyone with a batting or bowling line in the saved scorecard. */
    private Set<Long> playersIn(SportsMatchResult result) {
        Set<Long> playerIds = new HashSet<>();
        if (result.getId() == null) return playerIds;
        for (SportsMatchInnings inn : inningsRepo.findByMatchResultIdOrderByInningsNumber(result.getId())) {
            battingRepo.findByInningsIdOrderByBattingPosition(inn.getId())
                    .forEach(bp -> playerIds.add(bp.getPlayer().getId()));
            bowlingRepo.findByInningsIdOrderByBowlingOrder(inn.getId())
                    .forEach(bp -> playerIds.add(bp.getPlayer().getId()));
        }
        return playerIds;
    }

    private void deleteInnings(SportsMatchResult result) {
        if (result.getId() == null) return;
        List<SportsMatchInnings> existingInnings = inningsRepo.findByMatchResultIdOrderByInningsNumber(result.getId());
        if (existingInnings.isEmpty()) return;
        for (SportsMatchInnings existingInn : existingInnings) {
            battingRepo.deleteAll(battingRepo.findByInningsIdOrderByBattingPosition(existingInn.getId()));
            bowlingRepo.deleteAll(bowlingRepo.findByInningsIdOrderByBowlingOrder(existingInn.getId()));
        }
        inningsRepo.deleteAll(existingInnings);
        inningsRepo.flush();
    }

    private SportsAuctionTeam resolveMatchTeam(SportsTournamentMatch match, Long teamId) {
        if (match != null && match.getTeamA() != null && Objects.equals(match.getTeamA().getId(), teamId)) {
            return match.getTeamA();
        }
        if (match != null && match.getTeamB() != null && Objects.equals(match.getTeamB().getId(), teamId)) {
            return match.getTeamB();
        }
        return teamRepo.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", teamId));
    }

    private void saveInnings(SportsMatchResult result, List<SportsMatchResultDetailRequest.InningsRequest> inningsReqs) {
        deleteInnings(result);
        SportsTournamentMatch match = result.getMatch();
        for (var inReq : inningsReqs) {
            SportsAuctionTeam battingTeam = resolveMatchTeam(match, inReq.battingTeamId());
            SportsAuctionTeam bowlingTeam = resolveMatchTeam(match, inReq.bowlingTeamId());

            BigDecimal overs = parsOvers(inReq.totalOvers());
            BigDecimal trueOvers = com.manacommunity.api.sports.util.CricketOversUtils
                .oversNotationToTrueOvers(inReq.totalOvers(), 6);
            BigDecimal runRate = trueOvers.compareTo(BigDecimal.ZERO) > 0
                ? new BigDecimal(inReq.totalRuns()).divide(trueOvers, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

            SportsMatchInnings innings = SportsMatchInnings.builder()
                .matchResult(result)
                .inningsNumber(inReq.inningsNumber())
                .battingTeam(battingTeam)
                .bowlingTeam(bowlingTeam)
                .totalRuns(inReq.totalRuns())
                .totalWickets(inReq.totalWickets())
                .totalOvers(overs)
                .extras(inReq.extras())
                .extrasDetail(normalizeJsonString(inReq.extrasDetail()))
                .target(inReq.target())
                .runRate(runRate)
                .fallOfWickets(normalizeJsonString(inReq.fallOfWickets()))
                .build();
            inningsRepo.save(innings);

            if (inReq.batting() != null) {
                for (var bat : inReq.batting()) {
                    SportsAuctionPlayer player = playerRepo.findById(bat.playerId())
                        .orElseThrow(() -> new ResourceNotFoundException("Player", bat.playerId()));
                    BigDecimal sr = bat.ballsFaced() > 0
                        ? new BigDecimal(bat.runsScored() * 100).divide(new BigDecimal(bat.ballsFaced()), 2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
                    battingRepo.save(SportsBattingPerformance.builder()
                        .innings(innings)
                        .player(player)
                        .battingPosition(bat.battingPosition())
                        .runsScored(bat.runsScored())
                        .ballsFaced(bat.ballsFaced())
                        .fours(bat.fours())
                        .sixes(bat.sixes())
                        .strikeRate(sr)
                        .dismissalType(bat.dismissalType() != null ? DismissalType.valueOf(bat.dismissalType()) : null)
                        .dismissedBy(bat.dismissedByPlayerId() != null ? playerRepo.findById(bat.dismissedByPlayerId()).orElse(null) : null)
                        .fielder(bat.fielderPlayerId() != null ? playerRepo.findById(bat.fielderPlayerId()).orElse(null) : null)
                        .build());
                }
            }

            if (inReq.bowling() != null) {
                for (var bowl : inReq.bowling()) {
                    SportsAuctionPlayer player = playerRepo.findById(bowl.playerId())
                        .orElseThrow(() -> new ResourceNotFoundException("Player", bowl.playerId()));
                    BigDecimal oversB = parsOvers(bowl.oversBowled());
                    BigDecimal trueOversB = com.manacommunity.api.sports.util.CricketOversUtils
                        .oversNotationToTrueOvers(bowl.oversBowled(), 6);
                    BigDecimal eco = trueOversB.compareTo(BigDecimal.ZERO) > 0
                        ? new BigDecimal(bowl.runsConceded()).divide(trueOversB, 2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
                    bowlingRepo.save(SportsBowlingPerformance.builder()
                        .innings(innings)
                        .player(player)
                        .bowlingOrder(bowl.bowlingOrder())
                        .oversBowled(oversB)
                        .maidens(bowl.maidens())
                        .runsConceded(bowl.runsConceded())
                        .wicketsTaken(bowl.wicketsTaken())
                        .economyRate(eco)
                        .dotBalls(bowl.dotBalls())
                        .wides(bowl.wides())
                        .noBalls(bowl.noBalls())
                        .build());
                }
            }
        }
    }

    @Transactional(readOnly = true)
    public SportsMatchDetailResponse getMatchDetail(Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));

        SportsMatchResult result = resultRepo.findByMatchId(matchId).orElse(null);

        TeamInfo teamAInfo = match.getTeamA() != null
            ? new TeamInfo(match.getTeamA().getId(), match.getTeamA().getTeamName(), match.getTeamA().getColorHex(), match.getTeamA().getLogoUrl())
            : new TeamInfo(null, "TBD", "#555", null);
        TeamInfo teamBInfo = match.getTeamB() != null
            ? new TeamInfo(match.getTeamB().getId(), match.getTeamB().getTeamName(), match.getTeamB().getColorHex(), match.getTeamB().getLogoUrl())
            : new TeamInfo(null, "TBD", "#555", null);

        PlayerBrief mom = null, bestBat = null, bestBowl = null;
        String tossWinnerName = null;
        if (result != null) {
            if (result.getManOfMatch() != null) mom = toPlayerBrief(result.getManOfMatch());
            if (result.getBestBatter() != null) bestBat = toPlayerBrief(result.getBestBatter());
            if (result.getBestBowler() != null) bestBowl = toPlayerBrief(result.getBestBowler());
            if (result.getTossWinner() != null) tossWinnerName = result.getTossWinner().getTeamName();
        }
        if (tossWinnerName == null && match.getTossWinner() != null) {
            tossWinnerName = match.getTossWinner().getTeamName();
        }
        String tossDecision = result != null && result.getTossDecision() != null
                ? result.getTossDecision()
                : match.getTossDecision();

        int bpo = ballsPerOver(match);
        List<InningsDetail> inningsDetails = new ArrayList<>();
        if (result != null) {
            List<SportsMatchInnings> inningsList = inningsRepo.findByMatchResultIdOrderByInningsNumber(result.getId());
            for (SportsMatchInnings inn : inningsList) {
                List<SportsBattingPerformance> batPerfs = battingRepo.findByInningsIdOrderByBattingPosition(inn.getId());
                List<SportsBowlingPerformance> bowlPerfs = bowlingRepo.findByInningsIdOrderByBowlingOrder(inn.getId());
                inningsDetails.add(toInningsDetail(inn, batPerfs, bowlPerfs));
            }
        }
        if (inningsDetails.isEmpty()) {
            inningsDetails.addAll(buildDetailInningsFallback(match, bpo));
        }

        Long configId = match.getConfig().getId();
        List<PlayerStatsRow> topRuns = statsRepo.findByConfigIdOrderByTotalRunsDesc(configId)
            .stream().limit(5).map(this::toPlayerStatsRow).toList();
        List<PlayerStatsRow> topWickets = statsRepo.findByConfigIdOrderByTotalWicketsDesc(configId)
            .stream().limit(5).map(this::toPlayerStatsRow).toList();

        return new SportsMatchDetailResponse(
            match.getId(),
            match.getRound() != null ? match.getRound().name() : "TBD",
            match.getMatchNumber() != null ? match.getMatchNumber() : 0,
            match.getScheduledAt() != null ? match.getScheduledAt().toString() : "",
            match.getStatus().name(),
            teamAInfo, teamBInfo,
            match.getResultType() != null ? match.getResultType().name() : null,
            match.getScoreTeamA(), match.getScoreTeamB(),
            match.getWinMargin(),
            match.getWinner() != null ? match.getWinner().getTeamName() : null,
            match.getMatchSummary(), match.getMatchNotes(),
            tossWinnerName,
            tossDecision,
            mom, bestBat, bestBowl,
            match.getUmpires(),
            match.getVenue() != null ? match.getVenue().getName() : null,
            match.getCourt() != null ? match.getCourt().getName() : null,
            inningsDetails,
            topRuns, topWickets
        );
    }

    @Transactional(readOnly = true)
    public List<PlayerStatsRow> getLeaderboard(Long configId, String type) {
        return switch (type) {
            case "runs" -> statsRepo.findByConfigIdOrderByTotalRunsDesc(configId)
                .stream().map(this::toPlayerStatsRow).toList();
            case "wickets" -> statsRepo.findByConfigIdOrderByTotalWicketsDesc(configId)
                .stream().map(this::toPlayerStatsRow).toList();
            case "mvp" -> statsRepo.findByConfigIdOrderByManOfMatchCountDesc(configId)
                .stream().map(this::toPlayerStatsRow).toList();
            default -> Collections.emptyList();
        };
    }

    @Transactional(readOnly = true)
    public List<PlayerStatsRow> getPlayerCareerStats(Long playerId) {
        return statsRepo.findByPlayerId(playerId).stream()
            .map(this::toPlayerStatsRow).toList();
    }

    private void recalculatePlayerStats(Long configId, SportsTournamentMatch match) {
        Set<Long> playerIds = new HashSet<>();

        List<SportsMatchResult> results = resultRepo.findByMatch_Config_Id(configId);

        for (SportsMatchResult r : results) {
            List<SportsMatchInnings> inns = inningsRepo.findByMatchResultIdOrderByInningsNumber(r.getId());
            for (SportsMatchInnings inn : inns) {
                battingRepo.findByInningsIdOrderByBattingPosition(inn.getId())
                    .forEach(bp -> playerIds.add(bp.getPlayer().getId()));
                bowlingRepo.findByInningsIdOrderByBowlingOrder(inn.getId())
                    .forEach(bp -> playerIds.add(bp.getPlayer().getId()));
            }

            if (r.getManOfMatch() != null) playerIds.add(r.getManOfMatch().getId());
        }

        for (Long playerId : playerIds) {
            recalculateSinglePlayer(configId, playerId);
        }
    }

    private void recalculateSinglePlayer(Long configId, Long playerId) {
        List<SportsBattingPerformance> allBatting = battingRepo.findByPlayerIdAndInnings_MatchResult_Match_Config_Id(playerId, configId);
        List<SportsBowlingPerformance> allBowling = bowlingRepo.findByPlayerIdAndInnings_MatchResult_Match_Config_Id(playerId, configId);

        SportsAuctionPlayer player = playerRepo.findById(playerId).orElse(null);
        if (player == null) return;
        SportsTournamentConfig config = configRepo.findById(configId).orElse(null);
        if (config == null) return;

        int totalRuns = allBatting.stream().mapToInt(SportsBattingPerformance::getRunsScored).sum();
        int totalBalls = allBatting.stream().mapToInt(SportsBattingPerformance::getBallsFaced).sum();
        int highScore = allBatting.stream().mapToInt(SportsBattingPerformance::getRunsScored).max().orElse(0);
        int totalFours = allBatting.stream().mapToInt(SportsBattingPerformance::getFours).sum();
        int totalSixes = allBatting.stream().mapToInt(SportsBattingPerformance::getSixes).sum();
        int fifties = (int) allBatting.stream().filter(b -> b.getRunsScored() >= 50 && b.getRunsScored() < 100).count();
        int hundreds = (int) allBatting.stream().filter(b -> b.getRunsScored() >= 100).count();
        long dismissals = allBatting.stream().filter(b -> b.getDismissalType() != null && b.getDismissalType() != DismissalType.NOT_OUT).count();

        int totalWickets = allBowling.stream().mapToInt(SportsBowlingPerformance::getWicketsTaken).sum();
        int totalRunsConceded = allBowling.stream().mapToInt(SportsBowlingPerformance::getRunsConceded).sum();
        int totalBallsBowled = allBowling.stream()
            .mapToInt(b -> com.manacommunity.api.sports.util.CricketOversUtils.bigDecimalNotationToBalls(b.getOversBowled()))
            .sum();
        BigDecimal trueTotalOversBowled = totalBallsBowled > 0
            ? BigDecimal.valueOf(totalBallsBowled).divide(BigDecimal.valueOf(6), 6, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        String bestBowling = allBowling.stream()
            .max(Comparator.comparingInt(SportsBowlingPerformance::getWicketsTaken)
                .thenComparing(b -> -b.getRunsConceded()))
            .map(b -> b.getWicketsTaken() + "/" + b.getRunsConceded())
            .orElse(null);

        BigDecimal batAvg = dismissals > 0
            ? new BigDecimal(totalRuns).divide(new BigDecimal(dismissals), 2, RoundingMode.HALF_UP)
            : BigDecimal.valueOf(totalRuns);
        BigDecimal batSR = totalBalls > 0
            ? new BigDecimal(totalRuns * 100).divide(new BigDecimal(totalBalls), 2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;
        BigDecimal bowlAvg = totalWickets > 0
            ? new BigDecimal(totalRunsConceded).divide(new BigDecimal(totalWickets), 2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;
        BigDecimal eco = trueTotalOversBowled.compareTo(BigDecimal.ZERO) > 0
            ? new BigDecimal(totalRunsConceded).divide(trueTotalOversBowled, 2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        long momCount = resultRepo.findByMatch_Config_Id(configId).stream()
            .filter(r -> r.getManOfMatch() != null && r.getManOfMatch().getId().equals(playerId))
            .count();

        Set<Long> matchIds = new HashSet<>();
        allBatting.forEach(b -> matchIds.add(b.getInnings().getMatchResult().getMatch().getId()));
        allBowling.forEach(b -> matchIds.add(b.getInnings().getMatchResult().getMatch().getId()));

        long fielderCatches = battingRepo.countByFielderIdAndDismissalTypeAndConfigId(playerId, DismissalType.CAUGHT, configId);

        SportsPlayerTournamentStats stats = statsRepo.findByConfigIdAndPlayerId(configId, playerId)
            .orElseGet(() -> SportsPlayerTournamentStats.builder().config(config).player(player).build());

        stats.setMatchesPlayed(matchIds.size());
        stats.setInningsBatted(allBatting.size());
        stats.setInningsBowled(allBowling.size());
        stats.setTotalRuns(totalRuns);
        stats.setHighestScore(highScore);
        stats.setBattingAverage(batAvg);
        stats.setBattingStrikeRate(batSR);
        stats.setFifties(fifties);
        stats.setHundreds(hundreds);
        stats.setFours(totalFours);
        stats.setSixes(totalSixes);
        stats.setTotalWickets(totalWickets);
        stats.setBestBowling(bestBowling);
        stats.setBowlingAverage(bowlAvg);
        stats.setEconomyRate(eco);
        stats.setCatches((int) fielderCatches);
        stats.setManOfMatchCount((int) momCount);

        statsRepo.save(stats);
    }

    private List<InningsDetail> buildDetailInningsFallback(SportsTournamentMatch match, int ballsPerOver) {
        List<SportsMatchBallEvent> balls = ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(match.getId());
        if (balls != null && !balls.isEmpty()) {
            Map<Long, String> playerNames = new HashMap<>();
            for (SportsMatchBallEvent b : balls) {
                if (b.getBatsman() != null && b.getBatsman().getId() != null) {
                    playerNames.putIfAbsent(b.getBatsman().getId(), b.getBatsman().getPlayerName());
                }
                if (b.getNonStriker() != null && b.getNonStriker().getId() != null) {
                    playerNames.putIfAbsent(b.getNonStriker().getId(), b.getNonStriker().getPlayerName());
                }
                if (b.getBowler() != null && b.getBowler().getId() != null) {
                    playerNames.putIfAbsent(b.getBowler().getId(), b.getBowler().getPlayerName());
                }
                if (b.getDismissedPlayer() != null && b.getDismissedPlayer().getId() != null) {
                    playerNames.putIfAbsent(b.getDismissedPlayer().getId(), b.getDismissedPlayer().getPlayerName());
                }
                if (b.getFielder() != null && b.getFielder().getId() != null) {
                    playerNames.putIfAbsent(b.getFielder().getId(), b.getFielder().getPlayerName());
                }
            }
            ParsedCricketScore parsedA = parseCricketScoreSummary(match.getScoreTeamA(), ballsPerOver);
            ParsedCricketScore parsedB = parseCricketScoreSummary(match.getScoreTeamB(), ballsPerOver);
            List<SportsMatchResultDetailRequest.InningsRequest> built = reconcileOverriddenInnings(
                    match, SportsScorecardBuilder.build(match, balls, ballsPerOver), parsedA, parsedB, ballsPerOver);
            return built.stream().map(inReq -> toInningsDetailFromRequest(match, inReq, playerNames, ballsPerOver)).toList();
        }
        ParsedCricketScore parsedA = parseCricketScoreSummary(match.getScoreTeamA(), ballsPerOver);
        ParsedCricketScore parsedB = parseCricketScoreSummary(match.getScoreTeamB(), ballsPerOver);
        if (parsedA != null && parsedB != null && match.getTeamA() != null && match.getTeamB() != null
                && parsedA.wickets() <= 10 && parsedB.wickets() <= 10) {
            return buildSummaryInningsFromOverrides(match, parsedA, parsedB).stream()
                    .map(inReq -> toInningsDetailFromRequest(match, inReq, Map.of(), ballsPerOver))
                    .toList();
        }
        return Collections.emptyList();
    }

    private InningsDetail toInningsDetailFromRequest(
            SportsTournamentMatch match,
            SportsMatchResultDetailRequest.InningsRequest inReq,
            Map<Long, String> playerNames,
            int ballsPerOver) {
        SportsAuctionTeam batTeam = resolveMatchTeam(match, inReq.battingTeamId());
        SportsAuctionTeam bowlTeam = resolveMatchTeam(match, inReq.bowlingTeamId());
        String oversNorm = normalizeCricketOvers(inReq.totalOvers(), ballsPerOver);
        BigDecimal trueOvers = com.manacommunity.api.sports.util.CricketOversUtils
                .oversNotationToTrueOvers(oversNorm, 6);
        String runRate = trueOvers.compareTo(BigDecimal.ZERO) > 0
                ? new BigDecimal(inReq.totalRuns()).divide(trueOvers, 2, RoundingMode.HALF_UP).toPlainString()
                : "0.00";
        List<BattingRow> batting = inReq.batting() == null ? List.of() : inReq.batting().stream().map(b -> {
            String sr = b.ballsFaced() > 0
                    ? new BigDecimal(b.runsScored() * 100).divide(new BigDecimal(b.ballsFaced()), 2, RoundingMode.HALF_UP).toPlainString()
                    : "0.00";
            return new BattingRow(
                    b.playerId(),
                    playerNames.getOrDefault(b.playerId(), "Player #" + b.playerId()),
                    b.battingPosition(), b.runsScored(), b.ballsFaced(), b.fours(), b.sixes(),
                    sr, b.dismissalType(),
                    b.dismissedByPlayerId() != null ? playerNames.get(b.dismissedByPlayerId()) : null,
                    b.fielderPlayerId() != null ? playerNames.get(b.fielderPlayerId()) : null);
        }).toList();
        List<BowlingRow> bowling = inReq.bowling() == null ? List.of() : inReq.bowling().stream().map(bw -> {
            String bwOvers = normalizeCricketOvers(bw.oversBowled(), ballsPerOver);
            BigDecimal trueBwOvers = com.manacommunity.api.sports.util.CricketOversUtils
                    .oversNotationToTrueOvers(bwOvers, 6);
            String eco = trueBwOvers.compareTo(BigDecimal.ZERO) > 0
                    ? new BigDecimal(bw.runsConceded()).divide(trueBwOvers, 2, RoundingMode.HALF_UP).toPlainString()
                    : "0.00";
            return new BowlingRow(
                    bw.playerId(),
                    playerNames.getOrDefault(bw.playerId(), "Player #" + bw.playerId()),
                    bw.bowlingOrder(), bwOvers, bw.maidens(), bw.runsConceded(), bw.wicketsTaken(),
                    eco, bw.dotBalls(), bw.wides(), bw.noBalls());
        }).toList();
        return new InningsDetail(
                inReq.inningsNumber(),
                batTeam.getTeamName(),
                bowlTeam.getTeamName(),
                inReq.totalRuns(), inReq.totalWickets(),
                oversNorm,
                inReq.extras(), inReq.extrasDetail(),
                inReq.target(), runRate,
                batting, bowling, inReq.fallOfWickets());
    }

    private InningsDetail toInningsDetail(SportsMatchInnings inn, List<SportsBattingPerformance> batPerfs, List<SportsBowlingPerformance> bowlPerfs) {
        return new InningsDetail(
            inn.getInningsNumber(),
            inn.getBattingTeam().getTeamName(),
            inn.getBowlingTeam().getTeamName(),
            inn.getTotalRuns(), inn.getTotalWickets(),
            inn.getTotalOvers().toPlainString(),
            inn.getExtras(), inn.getExtrasDetail(),
            inn.getTarget(),
            inn.getRunRate().toPlainString(),
            batPerfs.stream().map(this::toBattingRow).toList(),
            bowlPerfs.stream().map(this::toBowlingRow).toList(),
            inn.getFallOfWickets()
        );
    }

    private BattingRow toBattingRow(SportsBattingPerformance bp) {
        return new BattingRow(
            bp.getPlayer().getId(), bp.getPlayer().getPlayerName(),
            bp.getBattingPosition(), bp.getRunsScored(), bp.getBallsFaced(),
            bp.getFours(), bp.getSixes(), bp.getStrikeRate().toPlainString(),
            bp.getDismissalType() != null ? bp.getDismissalType().name() : null,
            bp.getDismissedBy() != null ? bp.getDismissedBy().getPlayerName() : null,
            bp.getFielder() != null ? bp.getFielder().getPlayerName() : null
        );
    }

    private BowlingRow toBowlingRow(SportsBowlingPerformance bp) {
        return new BowlingRow(
            bp.getPlayer().getId(), bp.getPlayer().getPlayerName(),
            bp.getBowlingOrder(), bp.getOversBowled().toPlainString(),
            bp.getMaidens(), bp.getRunsConceded(), bp.getWicketsTaken(),
            bp.getEconomyRate().toPlainString(),
            bp.getDotBalls(), bp.getWides(), bp.getNoBalls()
        );
    }

    private PlayerBrief toPlayerBrief(SportsAuctionPlayer p) {
        String teamName = p.getAssignedTeam() != null ? p.getAssignedTeam().getTeamName() : "";
        return new PlayerBrief(p.getId(), p.getPlayerName(), teamName);
    }

    private PlayerStatsRow toPlayerStatsRow(SportsPlayerTournamentStats s) {
        String teamName = s.getPlayer().getAssignedTeam() != null ? s.getPlayer().getAssignedTeam().getTeamName() : "";
        return new PlayerStatsRow(
            s.getPlayer().getId(), s.getPlayer().getPlayerName(), teamName,
            s.getMatchesPlayed(), s.getTotalRuns(), s.getTotalWickets(),
            s.getBattingAverage().toPlainString(), s.getBattingStrikeRate().toPlainString(),
            s.getEconomyRate().toPlainString(), s.getManOfMatchCount()
        );
    }

    private String normalizeJsonString(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        try {
            objectMapper.readTree(trimmed);
            return trimmed;
        } catch (Exception ignored) {
            try {
                return objectMapper.writeValueAsString(trimmed);
            } catch (Exception e) {
                return null;
            }
        }
    }

    private BigDecimal parsOvers(String overs) {
        if (overs == null || overs.isBlank()) return BigDecimal.ZERO;
        try {
            return new BigDecimal(overs);
        } catch (NumberFormatException e) {
            log.debug("Unparseable overs value '{}', defaulting to zero", overs);
            return BigDecimal.ZERO;
        }
    }
}
