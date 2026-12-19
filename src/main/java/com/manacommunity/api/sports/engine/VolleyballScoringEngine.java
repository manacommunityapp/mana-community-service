package com.manacommunity.api.sports.engine;

import com.manacommunity.api.sports.dto.SportsGenericScoreRequest;
import com.manacommunity.api.sports.scheduler.SportsMatchPeriodScore;
import com.manacommunity.api.sports.scheduler.SportsScoringConfig;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Volleyball and its variants. Every set is played to {@code pointsToWinPeriod}, except the
 * deciding one (the last possible set), which is shorter: {@code tiebreakPointsToWin}.
 * There is no upper cap.
 */
@Component
public class VolleyballScoringEngine implements ScoringEngine {

    private static final int DEFAULT_SET_POINTS = 25;

    @Override
    public String getSportType() {
        return "VOLLEYBALL";
    }

    @Override
    public Set<String> getSportTypes() {
        return Set.of("VOLLEYBALL", "BEACH_VOLLEYBALL", "GRASS_VOLLEYBALL", "THROWBALL");
    }

    @Override
    public void validateScoreEvent(SportsTournamentMatch match, SportsGenericScoreRequest req) {
        // no volleyball-specific checks
    }

    @Override
    public boolean checkPeriodWon(SportsTournamentMatch match, SportsMatchPeriodScore period, SportsScoringConfig config) {
        int a = period.getScoreTeamA();
        int b = period.getScoreTeamB();
        int target = setTarget(period.getPeriodNumber(), config);
        boolean reached = a >= target || b >= target;
        boolean winByTwo = config == null || !Boolean.FALSE.equals(config.getMustWinByTwo());
        return reached && (winByTwo ? Math.abs(a - b) >= 2 : a != b);
    }

    private int setTarget(Integer setNumber, SportsScoringConfig config) {
        if (config == null) return DEFAULT_SET_POINTS;
        int points = config.getPointsToWinPeriod() != null ? config.getPointsToWinPeriod() : DEFAULT_SET_POINTS;
        Integer sets = config.getPeriodsCount();
        Integer deciding = config.getTiebreakPointsToWin();
        boolean isDecidingSet = sets != null && sets > 1 && setNumber != null && setNumber >= sets;
        // A value of pointsToWinPeriod or more is left over from when this field was read as a cap.
        return isDecidingSet && deciding != null && deciding < points ? deciding : points;
    }

    @Override
    public boolean checkMatchWon(SportsTournamentMatch match, List<SportsMatchPeriodScore> periods, SportsScoringConfig config) {
        int setsToWin = config != null && config.getPeriodsToWin() != null ? config.getPeriodsToWin() : 3;
        long wonA = periods.stream()
                .filter(p -> checkPeriodWon(match, p, config) && p.getScoreTeamA() > p.getScoreTeamB()).count();
        long wonB = periods.stream()
                .filter(p -> checkPeriodWon(match, p, config) && p.getScoreTeamB() > p.getScoreTeamA()).count();
        return wonA >= setsToWin || wonB >= setsToWin;
    }

    @Override
    public String formatScoreTeamA(List<SportsMatchPeriodScore> periods) {
        String score = periods.stream().map(p -> String.valueOf(p.getScoreTeamA())).collect(Collectors.joining(", "));
        return score.isEmpty() ? "0" : score;
    }

    @Override
    public String formatScoreTeamB(List<SportsMatchPeriodScore> periods) {
        String score = periods.stream().map(p -> String.valueOf(p.getScoreTeamB())).collect(Collectors.joining(", "));
        return score.isEmpty() ? "0" : score;
    }
}
