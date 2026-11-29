package com.manacommunity.api.sports.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.SportsGenericMatchStateResponse;
import com.manacommunity.api.sports.dto.SportsGenericScoreResponse;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse;
import com.manacommunity.api.sports.dto.SportsPeriodScoreResponse;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsGenericScoringService;
import com.manacommunity.api.sports.scheduler.SportsLiveScoringService;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates RFC-4180 CSV scorecards for completed or live cricket and generic sports matches.
 */
@Service
@RequiredArgsConstructor
public class SportsMatchScorecardExportService {

    private final SportsTournamentMatchRepository matchRepo;
    private final SportsLiveScoringService liveScoringService;
    private final SportsGenericScoringService genericScoringService;

    @Transactional(readOnly = true)
    public String exportMatchScorecardCsv(Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));

        String sport = resolveSportName(match);
        StringBuilder sb = new StringBuilder();
        appendRow(sb, "Match ID", String.valueOf(match.getId()));
        appendRow(sb, "Sport", sport);
        appendRow(sb, "Status", match.getStatus() != null ? match.getStatus().name() : "");
        appendRow(sb, "Team A", match.getTeamA() != null ? match.getTeamA().getTeamName() : "TBD");
        appendRow(sb, "Team B", match.getTeamB() != null ? match.getTeamB().getTeamName() : "TBD");
        appendRow(sb, "Score A", safe(match.getScoreTeamA()));
        appendRow(sb, "Score B", safe(match.getScoreTeamB()));
        appendRow(sb, "Winner", match.getWinner() != null ? match.getWinner().getTeamName() : safe(match.getWinnerName()));
        appendRow(sb, "Margin", safe(match.getWinMargin()));
        sb.append('\n');

        if ("CRICKET".equalsIgnoreCase(sport)) {
            SportsLiveMatchStateResponse state = liveScoringService.getMatchState(matchId);
            appendCricketInningsCsv(sb, 1, state.innings1());
            appendCricketInningsCsv(sb, 2, state.innings2());
        } else {
            SportsGenericMatchStateResponse state = genericScoringService.getMatchState(matchId);
            appendRow(sb, "Period", "Label", state.teamAName(), state.teamBName());
            if (state.periods() != null) {
                for (SportsPeriodScoreResponse p : state.periods()) {
                    appendRow(sb, String.valueOf(p.periodNumber()), safe(p.periodLabel()),
                            String.valueOf(p.scoreTeamA()), String.valueOf(p.scoreTeamB()));
                }
            }
            sb.append('\n');
            appendRow(sb, "Event ID", "Period", "Minute", "Team", "Player", "Type", "Points", "Description");
            if (state.recentEvents() != null) {
                for (SportsGenericScoreResponse ev : state.recentEvents()) {
                    appendRow(sb,
                            String.valueOf(ev.id()),
                            String.valueOf(ev.periodNumber()),
                            ev.matchMinute() != null ? String.valueOf(ev.matchMinute()) : "",
                            safe(ev.teamName()),
                            safe(ev.playerName()),
                            safe(ev.eventType()),
                            String.valueOf(ev.pointsAwarded()),
                            safe(ev.description()));
                }
            }
        }
        return sb.toString();
    }

    private void appendCricketInningsCsv(StringBuilder sb, int inningsNo, SportsLiveMatchStateResponse.InningsState inn) {
        if (inn == null) return;
        appendRow(sb, "Innings " + inningsNo, safe(inn.battingTeamName()),
                inn.totalRuns() + "/" + inn.totalWickets() + " (" + safe(inn.totalOvers()) + " ov)",
                "RR: " + safe(inn.runRate()));
        appendRow(sb, "Batter", "Runs", "Balls", "4s", "6s", "SR", "Status");
        if (inn.batters() != null) {
            for (var b : inn.batters()) {
                appendRow(sb, safe(b.playerName()), String.valueOf(b.runs()), String.valueOf(b.balls()),
                        String.valueOf(b.fours()), String.valueOf(b.sixes()), safe(b.strikeRate()),
                        Boolean.TRUE.equals(b.isOut()) ? safe(b.dismissalText()) : "Not Out");
            }
        }
        appendRow(sb, "Bowler", "Overs", "Maidens", "Runs", "Wickets", "Economy", "Dots");
        if (inn.bowlers() != null) {
            for (var bw : inn.bowlers()) {
                appendRow(sb, safe(bw.playerName()), safe(bw.overs()), String.valueOf(bw.maidens()),
                        String.valueOf(bw.runs()), String.valueOf(bw.wickets()),
                        safe(bw.economy()), String.valueOf(bw.dots()));
            }
        }
        sb.append('\n');
    }

    private String resolveSportName(SportsTournamentMatch match) {
        if (match.getConfig() != null && match.getConfig().getEvent() != null
                && match.getConfig().getEvent().getSport() != null
                && match.getConfig().getEvent().getSport().getName() != null) {
            return match.getConfig().getEvent().getSport().getName().trim().toUpperCase();
        }
        return "CRICKET";
    }

    private static String safe(String val) {
        return val != null ? val : "";
    }

    private static void appendRow(StringBuilder sb, String... cols) {
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) sb.append(',');
            String cell = cols[i] != null ? cols[i].replace("\"", "\"\"") : "";
            sb.append('"').append(cell).append('"');
        }
        sb.append('\n');
    }
}
