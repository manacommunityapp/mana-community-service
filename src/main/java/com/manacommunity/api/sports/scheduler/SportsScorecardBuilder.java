package com.manacommunity.api.sports.scheduler;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.sports.dto.SportsMatchResultDetailRequest.BattingEntry;
import com.manacommunity.api.sports.dto.SportsMatchResultDetailRequest.BowlingEntry;
import com.manacommunity.api.sports.dto.SportsMatchResultDetailRequest.InningsRequest;
import com.manacommunity.api.sports.model.DismissalType;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.util.CricketOversUtils;
import com.manacommunity.api.sports.util.CricketScoringRules;

import java.util.*;

/** Turns the recorded deliveries of a cricket match into the innings of its saved scorecard. */
final class SportsScorecardBuilder {

    private static final ObjectMapper JSON = new ObjectMapper();

    private SportsScorecardBuilder() {}

    static List<InningsRequest> build(SportsTournamentMatch match, List<SportsMatchBallEvent> balls, int ballsPerOver) {
        List<InningsRequest> innings = new ArrayList<>();
        if (match.getTeamA() == null || match.getTeamB() == null) return innings;

        Integer target = null;
        for (int number = 1; number <= 2; number++) {
            final int n = number;
            List<SportsMatchBallEvent> played = balls.stream().filter(b -> b.getInningsNumber() == n).toList();
            if (played.isEmpty()) continue;
            boolean teamABats = CricketMatchSides.isTeamABatting(match, n);
            SportsAuctionTeam batting = teamABats ? match.getTeamA() : match.getTeamB();
            SportsAuctionTeam bowling = teamABats ? match.getTeamB() : match.getTeamA();
            InningsRequest built = buildInnings(n, batting, bowling, played, ballsPerOver, n == 2 ? target : null);
            innings.add(built);
            if (n == 1) target = built.totalRuns() + 1;
        }
        return innings;
    }

    private static InningsRequest buildInnings(int number, SportsAuctionTeam batting, SportsAuctionTeam bowling,
                                               List<SportsMatchBallEvent> balls, int ballsPerOver, Integer target) {
        Map<Long, Batter> batters = new LinkedHashMap<>();
        Map<Long, Bowler> bowlers = new LinkedHashMap<>();
        Map<String, Over> overs = new LinkedHashMap<>();
        List<String> fallOfWickets = new ArrayList<>();
        Map<String, Integer> extras = new HashMap<>();
        int legalBalls = 0;

        for (SportsMatchBallEvent ball : balls) {
            String type = ball.getExtrasType();
            int runs = value(ball.getRunsScored());
            int extraRuns = value(ball.getExtrasRuns());
            boolean legal = CricketScoringRules.isLegalDelivery(type);
            if (type != null) extras.merge(type, extraRuns, Integer::sum);
            if (legal) legalBalls++;

            Batter striker = batters.computeIfAbsent(ball.getBatsman().getId(), id -> new Batter());
            if (ball.getNonStriker() != null) {
                batters.computeIfAbsent(ball.getNonStriker().getId(), id -> new Batter());
            }
            striker.runs += runs;
            if (CricketScoringRules.isFacedByBatter(type)) striker.faced++;
            if (Boolean.TRUE.equals(ball.getIsSix())) striker.sixes++;
            else if (Boolean.TRUE.equals(ball.getIsBoundary())) striker.fours++;

            // Penalty runs are not bowled by anyone, so they add nothing to the bowler's figures.
            if (!"PENALTY".equals(type)) {
                Bowler bowler = bowlers.computeIfAbsent(ball.getBowler().getId(), id -> new Bowler());
                int conceded = CricketScoringRules.runsConceded(runs, type, extraRuns);
                bowler.runs += conceded;
                if (legal) bowler.balls++;
                if (legal && conceded == 0) bowler.dots++;
                if ("WIDE".equals(type)) bowler.wides += extraRuns;
                if ("NO_BALL".equals(type)) bowler.noBalls++;
                if (Boolean.TRUE.equals(ball.getIsWicket())
                        && CricketScoringRules.isCreditedToBowler(ball.getDismissalType())) {
                    bowler.wickets++;
                }
                // Counted from the legal balls, so a wide before an over's first ball belongs to that over.
                int overIndex = (legal ? legalBalls - 1 : legalBalls) / ballsPerOver;
                Over over = overs.computeIfAbsent(overIndex + ":" + ball.getBowler().getId(), k -> new Over());
                over.bowlerId = ball.getBowler().getId();
                over.runs += conceded;
                if (legal) over.balls++;
            }

            if (Boolean.TRUE.equals(ball.getIsWicket())) {
                SportsAuctionPlayer out = ball.getDismissedPlayer() != null ? ball.getDismissedPlayer() : ball.getBatsman();
                Batter dismissed = batters.computeIfAbsent(out.getId(), id -> new Batter());
                dismissed.dismissal = ball.getDismissalType();
                dismissed.fielderId = ball.getFielder() != null ? ball.getFielder().getId() : null;
                dismissed.dismissedById = CricketScoringRules.isCreditedToBowler(ball.getDismissalType())
                        ? ball.getBowler().getId() : null;
                fallOfWickets.add(ball.getTotalWickets() + "-" + ball.getTotalRuns()
                        + " (" + out.getPlayerName() + ", " + ball.getTotalOvers() + " ov)");
            }
        }

        for (Over over : overs.values()) {
            if (over.balls == ballsPerOver && over.runs == 0) bowlers.get(over.bowlerId).maidens++;
        }

        List<BattingEntry> battingEntries = new ArrayList<>();
        for (var entry : batters.entrySet()) {
            Batter b = entry.getValue();
            battingEntries.add(new BattingEntry(entry.getKey(), battingEntries.size() + 1, b.runs, b.faced,
                    b.fours, b.sixes, b.dismissal != null ? b.dismissal.name() : null,
                    b.dismissedById, b.fielderId));
        }
        List<BowlingEntry> bowlingEntries = new ArrayList<>();
        for (var entry : bowlers.entrySet()) {
            Bowler b = entry.getValue();
            // Stored in six-ball notation, which is what the run-rate and economy maths expect.
            bowlingEntries.add(new BowlingEntry(entry.getKey(), bowlingEntries.size() + 1,
                    CricketOversUtils.ballsToOversNotation(b.balls), b.maidens, b.runs, b.wickets,
                    b.dots, b.wides, b.noBalls));
        }

        SportsMatchBallEvent last = balls.get(balls.size() - 1);
        Map<String, Integer> extrasMap = new LinkedHashMap<>();
        extrasMap.put("b", extras.getOrDefault("BYE", 0));
        extrasMap.put("lb", extras.getOrDefault("LEG_BYE", 0));
        extrasMap.put("w", extras.getOrDefault("WIDE", 0));
        extrasMap.put("nb", extras.getOrDefault("NO_BALL", 0));
        extrasMap.put("p", extras.getOrDefault("PENALTY", 0));
        return new InningsRequest(number, batting.getId(), bowling.getId(),
                last.getTotalRuns(), last.getTotalWickets(), CricketOversUtils.ballsToOversNotation(legalBalls),
                extras.values().stream().mapToInt(Integer::intValue).sum(), toJson(extrasMap, "{}"), target,
                battingEntries, bowlingEntries, toJson(fallOfWickets, "[]"));
    }

    private static String toJson(Object value, String fallback) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return fallback;
        }
    }

    private static int value(Integer n) {
        return n != null ? n : 0;
    }

    private static final class Batter {
        int runs;
        int faced;
        int fours;
        int sixes;
        DismissalType dismissal;
        Long dismissedById;
        Long fielderId;
    }

    private static final class Bowler {
        int balls;
        int runs;
        int wickets;
        int maidens;
        int dots;
        int wides;
        int noBalls;
    }

    private static final class Over {
        Long bowlerId;
        int balls;
        int runs;
    }
}
