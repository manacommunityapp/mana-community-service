package com.manacommunity.api.sports.scheduler;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;


import com.manacommunity.api.security.AuditAction;

import com.manacommunity.api.security.AuditModule;

import com.manacommunity.api.security.AuditService;

import com.manacommunity.api.sports.dto.SportsMatchResultRequest;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsCourt;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Generates match fixtures for every supported tournament format and advances
 * brackets as results come in. Time slots come from {@link SportsTimeSlotAllocator}
 * and courts are distributed round-robin via {@link SportsCourtAllocator}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SportsBracketGenerator {

    private final SportsTournamentConfigRepository  configRepo;
    private final SportsTournamentGroupRepository   groupRepo;
    private final SportsTournamentMatchRepository   matchRepo;
    private final SportsGroupTeamStandingRepository standingRepo;
    private final SportsAuctionTeamRepository       teamRepo;
    private final SportsSeedingService              seeding;
    private final SportsTimeSlotAllocator           timeSlots;
    private final SportsCourtAllocator              courts;
    private final com.manacommunity.api.security.AuditService auditService;
    private final SportsTournamentRepository        tournamentRepo;

    /** Dispatch to the right generator for the config's tournament type. */
    public List<SportsTournamentMatch> generate(SportsTournamentConfig config, List<SportsAuctionTeam> teams) {
        return switch (config.getTournamentType()) {
            case KNOCKOUT, KNOCKOUT_SINGLE, CUSTOM   -> generateKnockout(config, teams);
            case GROUP_KNOCKOUT, GROUP_PLAYOFF        -> generateGroupKnockout(config, teams);
            case ROUND_ROBIN, LEAGUE                  -> generateRoundRobin(config, teams);
            case DOUBLE_ELIMINATION, KNOCKOUT_DOUBLE  -> generateDoubleElimination(config, teams);
            case SWISS                                -> generateSwissRound1(config, teams);
            case SUPER_LEAGUE                         -> generateSuperLeague(config, teams);
        };
    }

    // ═══════════════════════════════════════════════════════════════
    // 1. KNOCKOUT — single elimination bracket
    // ═══════════════════════════════════════════════════════════════
    private List<SportsTournamentMatch> generateKnockout(
            SportsTournamentConfig config, List<SportsAuctionTeam> teams) {

        int n         = teams.size();
        int rounds    = (int) Math.ceil(Math.log(n) / Math.log(2));  // ceil(log2(n))
        int slotCount = (int) Math.pow(2, rounds);                   // nearest power of 2
        int byes      = slotCount - n;

        List<SportsTournamentMatch> matches = new ArrayList<>();
        int matchDur  = Objects.requireNonNullElse(config.getMatchDurationMinutes(), 90);
        int breakMins = Objects.requireNonNullElse(config.getBreakBetweenMatchesMinutes(), 30);
        SportsTimeSlotAllocator.Cursor slots = timeSlots.cursor(config.getStartDate(), matchDur, breakMins);
        List<SportsCourt> venueCourts = courts.courtsFor(config);
        int courtIdx = 0;

        // ── Seeded bracket arrangement: Top half Seed 1, Bottom half Seed 2 ──
        List<SportsAuctionTeam> slotTeams = arrangeBracketSeeds(teams, slotCount);

        // ── Round 1 ─────────────────────────────────────────────
        int matchNum = 1;

        for (int i = 0; i < slotCount; i += 2) {
            SportsAuctionTeam teamA = slotTeams.get(i);
            SportsAuctionTeam teamB = slotTeams.get(i + 1);

            boolean isBye          = (teamB == null);
            MatchStatus status     = isBye ? MatchStatus.BYE : MatchStatus.SCHEDULED;
            SportsAuctionTeam autoWinner = isBye ? teamA : null;

            // A bye isn't played, so it does not consume a time slot (the cursor is
            // not advanced for it) — real matches keep consecutive times.
            matches.add(SportsTournamentMatch.builder()
                .config(config)
                .community(config.getCommunity())
                .round(rounds == 1 ? MatchRound.FINAL : roundLabel(rounds, 1))
                .roundNumber(1)
                .matchNumber(matchNum++)
                .bracketSlot(i / 2)
                .teamA(teamA)
                .teamB(teamB)
                .scheduledAt(isBye ? slots.peek() : slots.next())
                .durationMinutes(matchDur)
                .venue(config.getVenue())
                .court(courts.pick(venueCourts, courtIdx++))
                .status(status)
                .winner(autoWinner)
                .build());
        }

        // ── Subsequent rounds (placeholder — filled by advanceBracket) ──
        int prevRoundSize = slotCount / 2;
        for (int round = 2; round <= rounds; round++) {
            int roundSize = prevRoundSize / 2;
            MatchRound label = roundLabel(rounds, round);

            for (int i = 0; i < roundSize; i++) {
                matches.add(SportsTournamentMatch.builder()
                    .config(config)
                    .community(config.getCommunity())
                    .round(label)
                    .roundNumber(round)
                    .matchNumber(i + 1)
                    .bracketSlot(i)
                    .teamA(null)   // TBD — winner of earlier match
                    .teamB(null)
                    .placeholderTeamA("Winner M" + (2 * i + 1))
                    .placeholderTeamB("Winner M" + (2 * i + 2))
                    .scheduledAt(slots.next())
                    .durationMinutes(matchDur)
                    .venue(config.getVenue())
                    .court(courts.pick(venueCourts, courtIdx++))
                    .status(MatchStatus.SCHEDULED)
                    .build());
            }

            // Third place match (same slot as final, different schedule)
            if (round == rounds && Boolean.TRUE.equals(config.getThirdPlaceMatch())) {
                matches.add(SportsTournamentMatch.builder()
                    .config(config)
                    .community(config.getCommunity())
                    .round(MatchRound.THIRD_PLACE)
                    .roundNumber(round)
                    .matchNumber(99)
                    .placeholderTeamA("Loser SF 1")
                    .placeholderTeamB("Loser SF 2")
                    .scheduledAt(slots.next())
                    .durationMinutes(matchDur)
                    .venue(config.getVenue())
                    .court(courts.pick(venueCourts, courtIdx++))
                    .status(MatchStatus.SCHEDULED)
                    .build());
            }
            prevRoundSize = roundSize;
        }

        // ── Wire winnerAdvancesToMatchId links ──────────────────
        wireKnockoutLinks(matches);
        log.info("[KNOCKOUT] {} rounds, {} slots, {} byes, {} matches",
            rounds, slotCount, byes, matches.size());
        return matches;
    }

    /** After a result is entered, advance winner/loser and update standings. Returns the config. */
    @Transactional
    public SportsTournamentConfig applyResult(SportsMatchResultRequest req) {
        SportsTournamentMatch match = matchRepo.findById(req.matchId())
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", req.matchId()));

        final boolean wasCompleted = match.getStatus() == MatchStatus.COMPLETED;
        final SportsAuctionTeam prevWinner = match.getWinner();
        final String prevWinnerSide = match.getWinnerSide();
        final ResultType prevResultType = match.getResultType();

        match.setScoreTeamA(req.scoreTeamA());
        match.setScoreTeamB(req.scoreTeamB());
        match.setStatus(MatchStatus.COMPLETED);
        match.setCompletedAt(LocalDateTime.now());

        if (match.getGroup() != null && wasCompleted) {
            revertPreviousGroupStanding(match, prevWinner, prevWinnerSide, prevResultType);
        }

        if (req.winnerTeamId() != null) {
            Optional<SportsAuctionTeam> winnerOpt = teamRepo.findById(req.winnerTeamId());
            if (winnerOpt.isPresent()) {
                SportsAuctionTeam winner = winnerOpt.get();
                SportsAuctionTeam loser = (match.getTeamA() != null && winner.getId().equals(match.getTeamA().getId()))
                    ? match.getTeamB() : match.getTeamA();

                match.setWinner(winner);
                match.setWinnerName(winner.getTeamName());
                match.setWinnerSide(match.getTeamA() != null && winner.getId().equals(match.getTeamA().getId()) ? "A" : "B");
                matchRepo.save(match);

                auditService.record(
                    com.manacommunity.api.security.AuditAction.WINNER_DECLARED,
                    com.manacommunity.api.security.AuditModule.TOURNAMENT,
                    "SportsTournamentMatch", String.valueOf(match.getId()),
                    null,
                    "winnerTeamId=" + winner.getId() + ", score=" + req.scoreTeamA() + "-" + req.scoreTeamB());

                // Advance winner to next round match
                advanceWinnerToNextMatch(match, winner, winner.getTeamName(), Boolean.TRUE.equals(req.preserveDownstream()));

                // For double elimination: send loser to losers bracket
                if (match.getLoserSentToMatchId() != null && loser != null) {
                    SportsAuctionTeam prevLoser = (prevWinner == null) ? null
                        : (match.getTeamA() != null && prevWinner.getId().equals(match.getTeamA().getId()) ? match.getTeamB() : match.getTeamA());
                    matchRepo.findById(match.getLoserSentToMatchId()).ifPresent(losersMatch -> {
                        if (prevLoser != null && losersMatch.getTeamA() != null && losersMatch.getTeamA().getId().equals(prevLoser.getId())) {
                            losersMatch.setTeamA(loser);
                        } else if (prevLoser != null && losersMatch.getTeamB() != null && losersMatch.getTeamB().getId().equals(prevLoser.getId())) {
                            losersMatch.setTeamB(loser);
                        } else if (losersMatch.getTeamA() != null && losersMatch.getTeamA().getId().equals(loser.getId())) {
                            losersMatch.setTeamA(loser);
                        } else if (losersMatch.getTeamB() != null && losersMatch.getTeamB().getId().equals(loser.getId())) {
                            losersMatch.setTeamB(loser);
                        } else if (losersMatch.getTeamA() == null) {
                            losersMatch.setTeamA(loser);
                        } else {
                            losersMatch.setTeamB(loser);
                        }
                        matchRepo.save(losersMatch);
                    });
                }

                // Update group standings for group matches
                if (match.getGroup() != null) {
                    updateGroupStandings(match, winner, loser, req);
                }
            } else {
                String winnerName = req.winnerName() != null ? req.winnerName() : "Winner #" + req.winnerTeamId();
                match.setWinner(null);
                match.setWinnerName(winnerName);
                match.setWinnerSide(req.winnerSide());
                matchRepo.save(match);
                advanceWinnerToNextMatch(match, null, winnerName, Boolean.TRUE.equals(req.preserveDownstream()));
            }
        } else if (req.winnerName() != null && !req.winnerName().isBlank()) {
            match.setWinner(null);
            match.setWinnerName(req.winnerName());
            match.setWinnerSide(req.winnerSide());
            matchRepo.save(match);

            auditService.record(
                com.manacommunity.api.security.AuditAction.WINNER_DECLARED,
                com.manacommunity.api.security.AuditModule.TOURNAMENT,
                "SportsTournamentMatch", String.valueOf(match.getId()),
                null,
                "winnerName=" + req.winnerName() + ", side=" + req.winnerSide() + ", score=" + req.scoreTeamA() + "-" + req.scoreTeamB());

            advanceWinnerToNextMatch(match, null, req.winnerName(), Boolean.TRUE.equals(req.preserveDownstream()));
        } else {
            String side = req.winnerSide();
            if (side == null && req.scoreTeamA() != null && req.scoreTeamB() != null) {
                try {
                    int scA = Integer.parseInt(req.scoreTeamA().trim());
                    int scB = Integer.parseInt(req.scoreTeamB().trim());
                    if (scA > scB) side = "A";
                    else if (scB > scA) side = "B";
                } catch (Exception ignored) {}
            }

            if ("A".equalsIgnoreCase(side)) {
                SportsAuctionTeam winner = match.getTeamA();
                String winnerName = winner != null ? winner.getTeamName() : extractNote(match.getMatchNotes(), "homeName", match.getPlaceholderTeamA());
                match.setWinner(winner);
                match.setWinnerName(winnerName);
                match.setWinnerSide("A");
                matchRepo.save(match);
                advanceWinnerToNextMatch(match, winner, winnerName, Boolean.TRUE.equals(req.preserveDownstream()));
            } else if ("B".equalsIgnoreCase(side)) {
                SportsAuctionTeam winner = match.getTeamB();
                String winnerName = winner != null ? winner.getTeamName() : extractNote(match.getMatchNotes(), "awayName", match.getPlaceholderTeamB());
                match.setWinner(winner);
                match.setWinnerName(winnerName);
                match.setWinnerSide("B");
                matchRepo.save(match);
                advanceWinnerToNextMatch(match, winner, winnerName, Boolean.TRUE.equals(req.preserveDownstream()));
            } else {
                match.setWinner(null);
                match.setWinnerName(null);
                match.setWinnerSide(null);
                matchRepo.save(match);
                auditService.record(
                    com.manacommunity.api.security.AuditAction.WINNER_DECLARED,
                    com.manacommunity.api.security.AuditModule.TOURNAMENT,
                    "SportsTournamentMatch", String.valueOf(match.getId()),
                    null,
                    "result=DRAW/TIE, score=" + req.scoreTeamA() + "-" + req.scoreTeamB());

                // Update group standings for draws
                if (match.getGroup() != null) {
                    updateGroupStandingsForDraw(match, req);
                }
            }
        }

        // When the tournament FINAL concludes, automatically mark the tournament and config as COMPLETED!
        if (match.getRound() == MatchRound.FINAL && match.getConfig() != null) {
            SportsTournamentConfig cfg = match.getConfig();
            cfg.setStatus(SportsTournamentConfig.TournamentStatus.COMPLETED);
            configRepo.save(cfg);
            if (cfg.getEvent() != null && cfg.getEvent().getTournament() != null) {
                SportsTournament t = cfg.getEvent().getTournament();
                t.setRegistrationStatus(SportsEventStatus.COMPLETED);
                tournamentRepo.save(t);
            }
        }

        return match.getConfig();
    }

    /**
     * Takes back a match result so it can be corrected: the group table points and the
     * places it filled in later matches. Refuses, changing nothing, when one of those
     * matches has already started.
     */
    @Transactional
    public void revertResult(SportsTournamentMatch match) {
        boolean advanced = match.getWinner() != null || match.getWinnerName() != null;
        SportsTournamentMatch next = advanced && match.getWinnerAdvancesToMatchId() != null
                ? matchRepo.findById(match.getWinnerAdvancesToMatchId()).orElse(null) : null;
        SportsTournamentMatch losers = advanced && match.getLoserSentToMatchId() != null
                ? matchRepo.findById(match.getLoserSentToMatchId()).orElse(null) : null;
        requireCanModifyDownstream(next, match, true);
        requireCanModifyDownstream(losers, match, false);

        revertStandingAndFinalState(match);

        clearDownstreamMatchSlots(match, next, losers);

        match.setStatus(MatchStatus.LIVE);
        match.setCompletedAt(null);
        match.setWinner(null);
        match.setWinnerName(null);
        match.setWinnerSide(null);
        match.setResultType(null);
        match.setWinMargin(null);
        match.setMatchSummary(null);
        match.setManOfMatch(null);
        matchRepo.save(match);
    }

    /**
     * Reverts standings, final config status, and match outcome fields while leaving downstream
     * bracket slots intact so score adjustments that preserve the winner succeed even if later rounds played.
     */
    @Transactional
    public void revertStandingAndResultOnly(SportsTournamentMatch match) {
        if (match == null) return;
        revertStandingAndFinalState(match);
        match.setStatus(MatchStatus.LIVE);
        match.setCompletedAt(null);
        match.setWinner(null);
        match.setWinnerName(null);
        match.setWinnerSide(null);
        match.setResultType(null);
        match.setWinMargin(null);
        match.setMatchSummary(null);
        match.setManOfMatch(null);
        matchRepo.save(match);
    }

    /**
     * Clears downstream advancement slots after verifying neither downstream match already started
     * with a resolved competitor.
     */
    @Transactional
    public void clearDownstreamAdvancement(SportsTournamentMatch match) {
        if (match == null) return;
        SportsTournamentMatch next = match.getWinnerAdvancesToMatchId() != null
                ? matchRepo.findById(match.getWinnerAdvancesToMatchId()).orElse(null) : null;
        SportsTournamentMatch losers = match.getLoserSentToMatchId() != null
                ? matchRepo.findById(match.getLoserSentToMatchId()).orElse(null) : null;
        requireCanModifyDownstream(next, match, true);
        requireCanModifyDownstream(losers, match, false);
        clearDownstreamMatchSlots(match, next, losers);
    }

    private void revertStandingAndFinalState(SportsTournamentMatch match) {
        if (match.getGroup() != null) {
            revertPreviousGroupStanding(match, match.getWinner(), match.getWinnerSide(), match.getResultType());
        }
        if (match.getRound() == MatchRound.FINAL && match.getConfig() != null) {
            SportsTournamentConfig cfg = match.getConfig();
            cfg.setStatus(SportsTournamentConfig.TournamentStatus.LIVE);
            configRepo.save(cfg);
            if (cfg.getEvent() != null && cfg.getEvent().getTournament() != null) {
                SportsTournament t = cfg.getEvent().getTournament();
                t.setRegistrationStatus(SportsEventStatus.IN_PROGRESS);
                tournamentRepo.save(t);
            }
        }
    }

    private void clearDownstreamMatchSlots(SportsTournamentMatch match,
                                           SportsTournamentMatch next,
                                           SportsTournamentMatch losers) {
        if (next != null) {
            String slot = "Winner of Match #" + (match.getMatchNumber() != null ? match.getMatchNumber() : match.getId());
            if (Objects.equals(next.getWinnerFeedFromMatchA(), match.getId())) {
                next.setTeamA(null);
                next.setPlaceholderTeamA(slot);
            } else if (Objects.equals(next.getWinnerFeedFromMatchB(), match.getId())) {
                next.setTeamB(null);
                next.setPlaceholderTeamB(slot);
            }
            matchRepo.save(next);
        }
        if (losers != null) {
            SportsAuctionTeam teamA = match.getTeamA();
            SportsAuctionTeam teamB = match.getTeamB();
            if (teamA != null) {
                if (losers.getTeamA() != null && teamA.getId().equals(losers.getTeamA().getId())) losers.setTeamA(null);
                if (losers.getTeamB() != null && teamA.getId().equals(losers.getTeamB().getId())) losers.setTeamB(null);
            }
            if (teamB != null) {
                if (losers.getTeamA() != null && teamB.getId().equals(losers.getTeamA().getId())) losers.setTeamA(null);
                if (losers.getTeamB() != null && teamB.getId().equals(losers.getTeamB().getId())) losers.setTeamB(null);
            }
            matchRepo.save(losers);
        }
    }

    /** Removes one match's runs and balls from both teams' net run rate. */
    @Transactional
    public void removeFromNetRunRate(SportsTournamentMatch match, int runsA, int ballsA, int runsB, int ballsB) {
        if (match.getGroup() == null) return;
        removeFromNetRunRate(match.getGroup().getId(), match.getTeamA(), runsA, ballsA, runsB, ballsB);
        removeFromNetRunRate(match.getGroup().getId(), match.getTeamB(), runsB, ballsB, runsA, ballsA);
    }

    private void removeFromNetRunRate(Long groupId, SportsAuctionTeam team,
                                      int runsFor, int ballsFor, int runsAgainst, int ballsAgainst) {
        if (team == null) return;
        SportsGroupTeamStanding standing = standingRepo.findByGroupIdAndTeamId(groupId, team.getId());
        if (standing == null) return;

        int totalRunsFor = Math.max(0, Objects.requireNonNullElse(standing.getRunsFor(), 0) - runsFor);
        int totalRunsAgainst = Math.max(0, Objects.requireNonNullElse(standing.getRunsAgainst(), 0) - runsAgainst);
        int totalBallsFor = Math.max(0, Objects.requireNonNullElse(standing.getBallsFor(), 0) - ballsFor);
        int totalBallsAgainst = Math.max(0, Objects.requireNonNullElse(standing.getBallsAgainst(), 0) - ballsAgainst);

        standing.setRunsFor(totalRunsFor);
        standing.setRunsAgainst(totalRunsAgainst);
        standing.setBallsFor(totalBallsFor);
        standing.setBallsAgainst(totalBallsAgainst);
        standing.setOversFor(totalBallsFor / 6);
        standing.setOversAgainst(totalBallsAgainst / 6);
        double nrr = (totalBallsFor > 0 ? totalRunsFor / (totalBallsFor / 6.0) : 0.0)
                   - (totalBallsAgainst > 0 ? totalRunsAgainst / (totalBallsAgainst / 6.0) : 0.0);
        standing.setNetRunRate(Math.round(nrr * 1000.0) / 1000.0);
        standingRepo.save(standing);
    }

    private void requireCanModifyDownstream(SportsTournamentMatch downstream, SportsTournamentMatch match, boolean winnerBracket) {
        if (downstream == null) return;
        boolean startedOrDone = downstream.getStatus() == MatchStatus.LIVE
                || downstream.getStatus() == MatchStatus.IN_PROGRESS
                || downstream.getStatus() == MatchStatus.COMPLETED;
        if (!startedOrDone) return;

        if (winnerBracket && downstream.getStatus() == MatchStatus.LIVE && match != null) {
            boolean isSideA = resolveFeederSideA(downstream, match);
            SportsAuctionTeam existingTeam = isSideA ? downstream.getTeamA() : downstream.getTeamB();
            String existingName = isSideA
                    ? (existingTeam != null ? existingTeam.getTeamName()
                    : (downstream.getPlaceholderTeamA() != null ? downstream.getPlaceholderTeamA()
                    : extractNote(downstream.getMatchNotes(), "homeName", "")))
                    : (existingTeam != null ? existingTeam.getTeamName()
                    : (downstream.getPlaceholderTeamB() != null ? downstream.getPlaceholderTeamB()
                    : extractNote(downstream.getMatchNotes(), "awayName", "")));
            if (existingName == null || existingName.isBlank() || isPlaceholder(existingName)) {
                return;
            }
        }

        throw new com.manacommunity.api.exception.InvalidInputException(
                "Cannot reopen this match: match #" + (downstream.getMatchNumber() != null ? downstream.getMatchNumber() : downstream.getId())
                        + ", which depends on its result, is already " + downstream.getStatus().name() + ".");
    }

    private boolean resolveFeederSideA(SportsTournamentMatch next, SportsTournamentMatch match) {
        if (next.getWinnerFeedFromMatchA() != null && next.getWinnerFeedFromMatchA().equals(match.getId())) {
            return true;
        }
        if (next.getWinnerFeedFromMatchB() != null && next.getWinnerFeedFromMatchB().equals(match.getId())) {
            return false;
        }
        if (isMatchParticipant(next.getTeamA(), match)) return true;
        if (isMatchParticipant(next.getTeamB(), match)) return false;

        String aPlace = next.getPlaceholderTeamA() != null ? next.getPlaceholderTeamA() : extractNote(next.getMatchNotes(), "homeName", "");
        String bPlace = next.getPlaceholderTeamB() != null ? next.getPlaceholderTeamB() : extractNote(next.getMatchNotes(), "awayName", "");
        if (matchesFeederText(aPlace, match)) return true;
        if (matchesFeederText(bPlace, match)) return false;
        if (isPlaceholder(aPlace) && !isPlaceholder(bPlace)) return true;
        if (isPlaceholder(bPlace) && !isPlaceholder(aPlace)) return false;
        return match.getMatchNumber() == null || (match.getMatchNumber() % 2 != 0);
    }

    private boolean isMatchParticipant(SportsAuctionTeam candidate, SportsTournamentMatch match) {
        if (candidate == null || candidate.getId() == null || match == null) return false;
        return (match.getTeamA() != null && Objects.equals(candidate.getId(), match.getTeamA().getId()))
                || (match.getTeamB() != null && Objects.equals(candidate.getId(), match.getTeamB().getId()));
    }

    private void advanceWinnerToNextMatch(SportsTournamentMatch match, String winnerName) {
        advanceWinnerToNextMatch(match, null, winnerName, false);
    }

    private void advanceWinnerToNextMatch(SportsTournamentMatch match, SportsAuctionTeam winnerTeam, String winnerName) {
        advanceWinnerToNextMatch(match, winnerTeam, winnerName, false);
    }

    private void advanceWinnerToNextMatch(SportsTournamentMatch match, SportsAuctionTeam winnerTeam, String winnerName, boolean preserveDownstream) {
        if (match == null || (winnerTeam == null && (winnerName == null || winnerName.isBlank()))) return;
        final String effectiveWinnerName = winnerTeam != null ? winnerTeam.getTeamName() : winnerName;

        SportsTournamentMatch next = null;
        if (match.getWinnerAdvancesToMatchId() != null) {
            next = matchRepo.findById(match.getWinnerAdvancesToMatchId()).orElse(null);
        }

        if (next == null && match.getConfig() != null) {
            List<SportsTournamentMatch> configMatches = matchRepo.findByConfigIdOrderByScheduledAt(match.getConfig().getId());
            for (SportsTournamentMatch candidate : configMatches) {
                if (candidate.getId().equals(match.getId())) continue;
                if ((candidate.getWinnerFeedFromMatchA() != null && candidate.getWinnerFeedFromMatchA().equals(match.getId())) ||
                    (candidate.getWinnerFeedFromMatchB() != null && candidate.getWinnerFeedFromMatchB().equals(match.getId()))) {
                    next = candidate;
                    break;
                }
                String aPlace = candidate.getPlaceholderTeamA() != null ? candidate.getPlaceholderTeamA() : extractNote(candidate.getMatchNotes(), "homeName", "");
                String bPlace = candidate.getPlaceholderTeamB() != null ? candidate.getPlaceholderTeamB() : extractNote(candidate.getMatchNotes(), "awayName", "");
                if (matchesFeederText(aPlace, match) || matchesFeederText(bPlace, match)) {
                    next = candidate;
                    break;
                }
            }
        }

        if (next == null) return;

        if (match.getWinnerAdvancesToMatchId() == null) {
            match.setWinnerAdvancesToMatchId(next.getId());
            matchRepo.save(match);
        }

        boolean isSideA = resolveFeederSideA(next, match);

        boolean nextAlreadyStarted = next.getStatus() == MatchStatus.LIVE
                || next.getStatus() == MatchStatus.IN_PROGRESS
                || next.getStatus() == MatchStatus.COMPLETED;
        if (nextAlreadyStarted) {
            SportsAuctionTeam existingTeamA = next.getTeamA();
            SportsAuctionTeam existingTeamB = next.getTeamB();
            String existingNameA = existingTeamA != null
                    ? existingTeamA.getTeamName()
                    : (next.getPlaceholderTeamA() != null ? next.getPlaceholderTeamA() : extractNote(next.getMatchNotes(), "homeName", ""));
            String existingNameB = existingTeamB != null
                    ? existingTeamB.getTeamName()
                    : (next.getPlaceholderTeamB() != null ? next.getPlaceholderTeamB() : extractNote(next.getMatchNotes(), "awayName", ""));

            // If the winner is already competing in the next match (even on the opposite side after manual selection),
            // do not overwrite or reject historical paper-scorecard backfills.
            boolean alreadyInSideA = (winnerTeam != null && existingTeamA != null && Objects.equals(winnerTeam.getId(), existingTeamA.getId()))
                    || (effectiveWinnerName != null && existingNameA != null && effectiveWinnerName.trim().equalsIgnoreCase(existingNameA.trim()));
            boolean alreadyInSideB = (winnerTeam != null && existingTeamB != null && Objects.equals(winnerTeam.getId(), existingTeamB.getId()))
                    || (effectiveWinnerName != null && existingNameB != null && effectiveWinnerName.trim().equalsIgnoreCase(existingNameB.trim()));
            if (alreadyInSideA || alreadyInSideB) {
                return;
            }

            String targetSlotName = isSideA ? existingNameA : existingNameB;
            boolean slotStillPlaceholder = targetSlotName == null || targetSlotName.isBlank() || isPlaceholder(targetSlotName);
            if (preserveDownstream && !slotStillPlaceholder) {
                return;
            }
            if (!(next.getStatus() == MatchStatus.LIVE && slotStillPlaceholder)) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "Cannot change winner because next-round match #" + (next.getMatchNumber() != null ? next.getMatchNumber() : next.getId())
                                + " is already " + next.getStatus().name() + ".");
            }
        }

        if (isSideA) {
            next.setWinnerFeedFromMatchA(match.getId());
            next.setTeamA(winnerTeam);
            next.setPlaceholderTeamA(effectiveWinnerName);
        } else {
            next.setWinnerFeedFromMatchB(match.getId());
            next.setTeamB(winnerTeam);
            next.setPlaceholderTeamB(effectiveWinnerName);
        }

        String notes = next.getMatchNotes();
        String home = extractNote(notes, "homeName", "");
        String away = extractNote(notes, "awayName", "");
        String homeFlat = extractNote(notes, "homeFlat", "");
        String awayFlat = extractNote(notes, "awayFlat", "");
        String group = extractNote(notes, "groupName", "");

        String winnerFlat = extractWinnerFlat(match);

        if (isSideA) {
            home = effectiveWinnerName;
            if (winnerFlat != null && !winnerFlat.isBlank()) homeFlat = winnerFlat;
        } else {
            away = effectiveWinnerName;
            if (winnerFlat != null && !winnerFlat.isBlank()) awayFlat = winnerFlat;
        }

        next.setMatchNotes(String.format("{\"homeName\":\"%s\",\"homeFlat\":\"%s\",\"awayName\":\"%s\",\"awayFlat\":\"%s\",\"groupName\":\"%s\"}",
            home.replace("\"", "'"), homeFlat.replace("\"", "'"),
            away.replace("\"", "'"), awayFlat.replace("\"", "'"),
            group.replace("\"", "'")));

        matchRepo.save(next);
    }

    // ═══════════════════════════════════════════════════════════════
    // 2. GROUP_KNOCKOUT — groups + knockout stage
    // ═══════════════════════════════════════════════════════════════
    private List<SportsTournamentMatch> generateGroupKnockout(
            SportsTournamentConfig config, List<SportsAuctionTeam> teams) {

        int nGroups  = Objects.requireNonNullElse(config.getNumberOfGroups(), 2);
        int advPer   = Objects.requireNonNullElse(config.getTeamsAdvancingPerGroup(), 2);
        List<SportsTournamentMatch> matches = new ArrayList<>();
        LocalDateTime cursor = timeSlots.dayStart(config.getStartDate());
        int dur   = Objects.requireNonNullElse(config.getMatchDurationMinutes(), 90);
        int brk   = Objects.requireNonNullElse(config.getBreakBetweenMatchesMinutes(), 30);

        // Assign teams to groups (snake-draft for balanced seeding)
        // Team 1 → A, Team 2 → B, Team 3 → B, Team 4 → A …
        List<List<SportsAuctionTeam>> groupTeams = new ArrayList<>();
        for (int g = 0; g < nGroups; g++) groupTeams.add(new ArrayList<>());

        for (int i = 0; i < teams.size(); i++) {
            int row = i / nGroups;
            int col = (row % 2 == 0) ? (i % nGroups) : (nGroups - 1 - (i % nGroups));
            groupTeams.get(col).add(teams.get(i));
        }

        // ── Create group entities ────────────────────────────────
        char letter = 'A';
        for (int g = 0; g < nGroups; g++) {
            SportsTournamentGroup grp = SportsTournamentGroup.builder()
                .config(config)
                .groupName("Group " + (char)(letter + g))
                .groupOrder(g + 1)
                .build();
            grp = groupRepo.save(grp);

            // Standings
            List<SportsAuctionTeam> gt = groupTeams.get(g);
            for (int seed = 0; seed < gt.size(); seed++) {
                standingRepo.save(SportsGroupTeamStanding.builder()
                    .group(grp).team(gt.get(seed)).seedRank(seed + 1)
                    .played(0).won(0).lost(0).drawn(0).points(0).netRunRate(0.0)
                    .build());
            }

            // Group round-robin matches
            List<SportsTournamentMatch> groupMatches =
                roundRobinMatchesForGroup(grp, gt, config, cursor, dur, brk);
            matches.addAll(groupMatches);
            cursor = cursor.plusMinutes((long)(dur + brk) * groupMatches.size());
        }

        // ── Knockout placeholder matches ─────────────────────────
        // Total teams advancing = nGroups * advPer
        int advancing = nGroups * advPer;
        SportsTournamentConfig koConfig = config.toBuilder()
            .thirdPlaceMatch(config.getThirdPlaceMatch())
            .build();

        List<SportsTournamentMatch> koMatches = generateKnockout(koConfig,
            new ArrayList<>(Collections.nCopies(advancing, null))); // TBD teams
        // Adjust cursor and assign group-stage placeholders to knockout Round 1
        int r1Matches = advancing / 2;
        char[] letters = new char[]{'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H'};
        for (int i = 0; i < koMatches.size(); i++) {
            SportsTournamentMatch km = koMatches.get(i);
            if (km.getRoundNumber() != null && km.getRoundNumber() == 1 && i < r1Matches) {
                if (nGroups == 2 && advPer == 2) {
                    if (i == 0) {
                        km.setPlaceholderTeamA("1st Group A");
                        km.setPlaceholderTeamB("2nd Group B");
                    } else {
                        km.setPlaceholderTeamA("1st Group B");
                        km.setPlaceholderTeamB("2nd Group A");
                    }
                } else if (nGroups == 4 && advPer == 2) {
                    if (i == 0) { km.setPlaceholderTeamA("1st Group A"); km.setPlaceholderTeamB("2nd Group B"); }
                    else if (i == 1) { km.setPlaceholderTeamA("1st Group C"); km.setPlaceholderTeamB("2nd Group D"); }
                    else if (i == 2) { km.setPlaceholderTeamA("1st Group B"); km.setPlaceholderTeamB("2nd Group A"); }
                    else if (i == 3) { km.setPlaceholderTeamA("1st Group D"); km.setPlaceholderTeamB("2nd Group C"); }
                } else {
                    int gA = (i * 2) % nGroups;
                    int gB = (i * 2 + 1) % nGroups;
                    km.setPlaceholderTeamA("Top Group " + letters[gA]);
                    km.setPlaceholderTeamB("Top Group " + letters[gB]);
                }
            }
            km.setScheduledAt(cursor.plusMinutes((long) (dur + brk) * i));
        }
        matches.addAll(koMatches);

        log.info("[GROUP_KNOCKOUT] {} groups, {} teams advancing per group, {} total matches",
            nGroups, advPer, matches.size());
        return matches;
    }

    /** Called when group stage is complete — seeds winners into knockout */
    @Transactional
    public void seedKnockoutFromGroups(Long configId) {
        SportsTournamentConfig config = configRepo.findById(configId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentConfig", configId));
        int advPer = Objects.requireNonNullElse(config.getTeamsAdvancingPerGroup(), 2);

        List<SportsTournamentGroup> groups = groupRepo.findByConfigIdOrderByGroupOrder(configId);
        List<SportsAuctionTeam> advancingTeams = new ArrayList<>();

        // Collect top N from each group by points (then NRR)
        for (SportsTournamentGroup grp : groups) {
            List<SportsGroupTeamStanding> standings =
                standingRepo.findByGroupIdOrderByPointsDescNetRunRateDesc(grp.getId());
            standings.stream().limit(advPer)
                .forEach(s -> {
                    s.setQualified(true);
                    standingRepo.save(s);
                    if (s.getTeam() != null) {
                        advancingTeams.add(s.getTeam());
                    }
                });
        }

        // Seed into knockout round 1 matches (exclude group stages)
        List<SportsTournamentMatch> koBracket = matchRepo
            .findByConfigId(configId).stream()
            .filter(m -> m.getRound() != MatchRound.GROUP_STAGE && m.getRound() != MatchRound.LEAGUE_MATCH && m.getRound() != MatchRound.THIRD_PLACE)
            .sorted(Comparator.comparingInt(m -> Objects.requireNonNullElse(m.getRoundNumber(), 1)))
            .toList();

        // Standard cross seeding
        List<SportsAuctionTeam> seeded = seeding.crossSeed(advancingTeams, groups.size(), advPer);
        for (int i = 0; i < koBracket.size() && (i * 2 + 1) < seeded.size(); i++) {
            SportsTournamentMatch m = koBracket.get(i);
            m.setTeamA(seeded.get(i * 2));
            m.setTeamB(seeded.get(i * 2 + 1));
            matchRepo.save(m);
        }
        log.info("Seeded {} advancing teams into knockout bracket", advancingTeams.size());
    }

    // ═══════════════════════════════════════════════════════════════
    // 3. ROUND ROBIN — everyone vs everyone
    // ═══════════════════════════════════════════════════════════════
    private List<SportsTournamentMatch> generateRoundRobin(
            SportsTournamentConfig config, List<SportsAuctionTeam> teams) {

        List<SportsTournamentMatch> matches = new ArrayList<>();
        int n = teams.size();
        int dur = Objects.requireNonNullElse(config.getMatchDurationMinutes(), 90);
        int brk = Objects.requireNonNullElse(config.getBreakBetweenMatchesMinutes(), 30);
        SportsTimeSlotAllocator.Cursor slots = timeSlots.cursor(config.getStartDate(), dur, brk);
        List<SportsCourt> venueCourts = courts.courtsFor(config);
        int courtIdx = 0;
        int matchNum = 1;

        // ── Berger round-robin algorithm ────────────────────────
        // Fix team[0], rotate team[1..n-1] for each round
        List<SportsAuctionTeam> pool = new ArrayList<>(teams);
        if (n % 2 != 0) pool.add(null); // null = bye
        int totalSlots = pool.size();
        int rounds = totalSlots - 1;

        for (int round = 0; round < rounds; round++) {
            for (int i = 0; i < totalSlots / 2; i++) {
                SportsAuctionTeam teamA = pool.get(i);
                SportsAuctionTeam teamB = pool.get(totalSlots - 1 - i);

                if (teamA == null || teamB == null) continue; // bye round

                matches.add(SportsTournamentMatch.builder()
                    .config(config)
                    .community(config.getCommunity())
                    .round(MatchRound.LEAGUE_MATCH)
                    .roundNumber(round + 1)
                    .matchNumber(matchNum++)
                    .bracketSlot(i)
                    .teamA(teamA)
                    .teamB(teamB)
                    .scheduledAt(slots.next())
                    .durationMinutes(dur)
                    .venue(config.getVenue())
                    .court(courts.pick(venueCourts, courtIdx++))
                    .status(MatchStatus.SCHEDULED)
                    .build());
            }

            // Rotate: keep pool[0] fixed, rotate rest
            SportsAuctionTeam last = pool.remove(totalSlots - 1);
            pool.add(1, last);
        }

        log.info("[ROUND_ROBIN] {} teams, {} rounds, {} matches", n, rounds, matches.size());
        return matches;
    }

    // ═══════════════════════════════════════════════════════════════
    // 4. DOUBLE ELIMINATION — winners + losers bracket
    // ═══════════════════════════════════════════════════════════════
    private List<SportsTournamentMatch> generateDoubleElimination(
            SportsTournamentConfig config, List<SportsAuctionTeam> teams) {

        List<SportsTournamentMatch> matches = new ArrayList<>();
        int n         = teams.size();
        int rounds    = (int) Math.ceil(Math.log(n) / Math.log(2));
        int slotCount = (int) Math.pow(2, rounds);
        List<SportsAuctionTeam> slotTeams = new ArrayList<>(teams);
        while (slotTeams.size() < slotCount) slotTeams.add(null);

        int dur = Objects.requireNonNullElse(config.getMatchDurationMinutes(), 90);
        int brk = Objects.requireNonNullElse(config.getBreakBetweenMatchesMinutes(), 30);
        SportsTimeSlotAllocator.Cursor slots = timeSlots.cursor(config.getStartDate(), dur, brk);
        List<SportsCourt> venueCourts = courts.courtsFor(config);
        int courtIdx = 0;
        int matchNum = 1;

        // ── Winners Bracket ─────────────────────────────────────
        for (int round = 1; round <= rounds; round++) {
            int roundSize = slotCount / (int) Math.pow(2, round);
            for (int i = 0; i < roundSize; i++) {
                matches.add(SportsTournamentMatch.builder()
                    .config(config)
                    .community(config.getCommunity())
                    .round(MatchRound.WINNERS_BRACKET)
                    .roundNumber(round)
                    .matchNumber(matchNum++)
                    .bracketSlot(i)
                    .teamA(round == 1 ? slotTeams.get(i * 2) : null)
                    .teamB(round == 1 ? slotTeams.get(i * 2 + 1) : null)
                    .scheduledAt(slots.next())
                    .durationMinutes(dur)
                    .venue(config.getVenue())
                    .court(courts.pick(venueCourts, courtIdx++))
                    .status(MatchStatus.SCHEDULED)
                    .build());
            }
        }

        // ── Losers Bracket ──────────────────────────────────────
        int lbRounds = 2 * (rounds - 1);
        for (int round = 1; round <= lbRounds; round++) {
            int lbSize = (int)(slotCount / Math.pow(2, Math.ceil(round / 2.0) + 1));
            lbSize = Math.max(1, lbSize);
            for (int i = 0; i < lbSize; i++) {
                matches.add(SportsTournamentMatch.builder()
                    .config(config)
                    .community(config.getCommunity())
                    .round(MatchRound.LOSERS_BRACKET)
                    .roundNumber(round)
                    .matchNumber(matchNum++)
                    .bracketSlot(i)
                    .teamA(null).teamB(null)  // filled by advance logic
                    .scheduledAt(slots.next())
                    .durationMinutes(dur)
                    .venue(config.getVenue())
                    .court(courts.pick(venueCourts, courtIdx++))
                    .status(MatchStatus.SCHEDULED)
                    .build());
            }
        }

        // ── Grand Final ─────────────────────────────────────────
        matches.add(SportsTournamentMatch.builder()
            .config(config).community(config.getCommunity())
            .round(MatchRound.GRAND_FINAL).roundNumber(rounds + lbRounds + 1)
            .matchNumber(matchNum++)
            .scheduledAt(slots.next()).durationMinutes(dur).venue(config.getVenue())
            .court(courts.pick(venueCourts, courtIdx++))
            .status(MatchStatus.SCHEDULED).build());

        log.info("[DOUBLE_ELIM] {} rounds WB, {} rounds LB, {} total matches",
            rounds, lbRounds, matches.size());
        return matches;
    }

    // ═══════════════════════════════════════════════════════════════
    // 5. SWISS SYSTEM — score-paired rounds
    // ═══════════════════════════════════════════════════════════════
    private List<SportsTournamentMatch> generateSwissRound1(
            SportsTournamentConfig config, List<SportsAuctionTeam> teams) {

        int rounds = Objects.requireNonNullElse(
            config.getSwissRounds(),
            (int) Math.ceil(Math.log(teams.size()) / Math.log(2)));

        List<SportsTournamentMatch> matches = new ArrayList<>();
        LocalDateTime cursor = timeSlots.dayStart(config.getStartDate());
        int dur = Objects.requireNonNullElse(config.getMatchDurationMinutes(), 90);
        int brk = Objects.requireNonNullElse(config.getBreakBetweenMatchesMinutes(), 30);

        // Round 1: random pairing
        List<SportsAuctionTeam> shuffled = new ArrayList<>(teams);
        Collections.shuffle(shuffled);
        List<SportsTournamentMatch> round1 = pairSwissRound(config, shuffled, 1, cursor, dur, brk);
        matches.addAll(round1);

        log.info("[SWISS] {} rounds planned, round 1 generated ({} matches)",
            rounds, round1.size());
        return matches;
    }

    /** Called after each Swiss round result to generate next round pairing */
    @Transactional
    public List<SportsTournamentMatch> generateNextSwissRound(Long configId) {
        SportsTournamentConfig config = configRepo.findById(configId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentConfig", configId));

        int lastRound = matchRepo.findMaxSwissRound(configId).orElse(0);
        int nextRound = lastRound + 1;
        int maxRounds = Objects.requireNonNullElse(config.getSwissRounds(), 5);

        if (nextRound > maxRounds)
            throw new com.manacommunity.api.exception.AuctionStateException("Swiss tournament already completed " + maxRounds + " rounds");

        // Build score map: teamId → points
        Map<Long, Integer> scores = new HashMap<>();
        matchRepo.findByConfigIdOrderBySwissRoundNumber(configId).stream()
            .filter(m -> m.getStatus() == MatchStatus.COMPLETED)
            .forEach(m -> {
                if (m.getWinner() != null && m.getTeamA() != null && m.getTeamB() != null) {
                    Long wId = m.getWinner().getId();
                    Long lId = wId.equals(m.getTeamA().getId())
                        ? m.getTeamB().getId() : m.getTeamA().getId();
                    scores.merge(wId, config.getPointsForWin() != null ? config.getPointsForWin() : 2, Integer::sum);
                    scores.merge(lId, config.getPointsForLoss() != null ? config.getPointsForLoss() : 0, Integer::sum);
                } else if (m.getTeamA() != null && m.getTeamB() != null) {
                    int drawPts = config.getPointsForDraw() != null ? config.getPointsForDraw() : 1;
                    scores.merge(m.getTeamA().getId(), drawPts, Integer::sum);
                    scores.merge(m.getTeamB().getId(), drawPts, Integer::sum);
                }
            });

        Set<Long> teamIdsInConfig = new HashSet<>();
        matchRepo.findByConfigId(configId).forEach(m -> {
            if (m.getTeamA() != null) teamIdsInConfig.add(m.getTeamA().getId());
            if (m.getTeamB() != null) teamIdsInConfig.add(m.getTeamB().getId());
        });
        List<SportsAuctionTeam> tournamentTeams = teamRepo.findAllById(teamIdsInConfig);

        tournamentTeams.sort((a, b) -> {
            int sa = scores.getOrDefault(a.getId(), 0);
            int sb = scores.getOrDefault(b.getId(), 0);
            if (sa != sb) return sb - sa;
            return (int)(Math.random() * 3 - 1); // random tiebreak
        });

        // Build set of already-played pairs to avoid rematches
        Set<String> playedPairs = matchRepo.findByConfigId(configId).stream()
            .filter(m -> m.getTeamA() != null && m.getTeamB() != null)
            .map(m -> Math.min(m.getTeamA().getId(), m.getTeamB().getId()) + "-"
                    + Math.max(m.getTeamA().getId(), m.getTeamB().getId()))
            .collect(Collectors.toSet());

        // Pair adjacent teams by score, avoid rematches
        List<SportsAuctionTeam> paired = swissPairNoRematches(tournamentTeams, playedPairs);
        LocalDateTime cursor = LocalDateTime.now().plusDays(1).withHour(9).withMinute(0);
        int dur = Objects.requireNonNullElse(config.getMatchDurationMinutes(), 90);
        int brk = Objects.requireNonNullElse(config.getBreakBetweenMatchesMinutes(), 30);

        List<SportsTournamentMatch> newMatches = pairSwissRound(config, paired, nextRound, cursor, dur, brk);
        matchRepo.saveAll(newMatches);
        log.info("[SWISS] Round {} generated ({} matches)", nextRound, newMatches.size());
        return newMatches;
    }

    // ═══════════════════════════════════════════════════════════════
    // 6. SUPER LEAGUE — IPL-style top-4 playoffs
    // ═══════════════════════════════════════════════════════════════
    private List<SportsTournamentMatch> generateSuperLeague(
            SportsTournamentConfig config, List<SportsAuctionTeam> teams) {

        // Phase 1: Full round-robin league stage (everyone vs everyone)
        List<SportsTournamentMatch> leagueMatches = generateRoundRobin(config, teams);

        // Phase 2: Playoffs for top 4
        int dur = Objects.requireNonNullElse(config.getMatchDurationMinutes(), 90);
        LocalDateTime playoffStart = config.getStartDate()
            .plusDays((long) leagueMatches.size() / 2 + 1).atTime(19, 0);
        List<SportsCourt> venueCourts = courts.courtsFor(config);

        List<SportsTournamentMatch> playoffs = List.of(
            buildPlayoffMatch(config, MatchRound.QUALIFIER_1,  1, playoffStart,             dur, venueCourts, 0),
            buildPlayoffMatch(config, MatchRound.ELIMINATOR,   2, playoffStart.plusDays(1), dur, venueCourts, 1),
            buildPlayoffMatch(config, MatchRound.QUALIFIER_2,  3, playoffStart.plusDays(3), dur, venueCourts, 2),
            buildPlayoffMatch(config, MatchRound.SUPER_FINAL,  4, playoffStart.plusDays(5), dur, venueCourts, 3)
        );

        List<SportsTournamentMatch> all = new ArrayList<>(leagueMatches);
        all.addAll(playoffs);
        log.info("[SUPER_LEAGUE] {} league + {} playoff = {} total",
            leagueMatches.size(), playoffs.size(), all.size());
        return all;
    }

    // ═══════════════════════════════════════════════════════════════
    // STANDINGS UPDATE
    // ═══════════════════════════════════════════════════════════════
    private SportsGroupTeamStanding getOrCreateStanding(SportsTournamentGroup group, SportsAuctionTeam team) {
        if (group == null || team == null || team.getId() == null) return null;
        SportsGroupTeamStanding s = standingRepo.findByGroupIdAndTeamId(group.getId(), team.getId());
        if (s == null) {
            s = SportsGroupTeamStanding.builder()
                .group(group)
                .team(team)
                .seedRank(0)
                .played(0).won(0).lost(0).drawn(0).points(0).netRunRate(0.0)
                .build();
            s = standingRepo.save(s);
        }
        return s;
    }

    private void revertPreviousGroupStanding(SportsTournamentMatch match,
            SportsAuctionTeam prevWinner, String prevWinnerSide, ResultType prevResultType) {
        if (match == null || match.getGroup() == null || match.getConfig() == null) return;
        Long groupId = match.getGroup().getId();
        int ptsWin  = Objects.requireNonNullElse(match.getConfig().getPointsForWin(), 2);
        int ptsDraw = Objects.requireNonNullElse(match.getConfig().getPointsForDraw(), 1);
        int ptsLoss = Objects.requireNonNullElse(match.getConfig().getPointsForLoss(), 0);

        boolean wasDraw = prevResultType == ResultType.DRAW || prevResultType == ResultType.TIE || prevResultType == ResultType.NO_RESULT
                || (prevWinner == null && prevWinnerSide == null);

        if (wasDraw) {
            if (match.getTeamA() != null) {
                SportsGroupTeamStanding sa = standingRepo.findByGroupIdAndTeamId(groupId, match.getTeamA().getId());
                if (sa != null) {
                    sa.setPlayed(Math.max(0, sa.getPlayed() - 1));
                    sa.setDrawn(Math.max(0, sa.getDrawn() - 1));
                    sa.setPoints(Math.max(0, sa.getPoints() - ptsDraw));
                    standingRepo.save(sa);
                }
            }
            if (match.getTeamB() != null) {
                SportsGroupTeamStanding sb = standingRepo.findByGroupIdAndTeamId(groupId, match.getTeamB().getId());
                if (sb != null) {
                    sb.setPlayed(Math.max(0, sb.getPlayed() - 1));
                    sb.setDrawn(Math.max(0, sb.getDrawn() - 1));
                    sb.setPoints(Math.max(0, sb.getPoints() - ptsDraw));
                    standingRepo.save(sb);
                }
            }
            return;
        }

        SportsAuctionTeam resolvedPrevWinner = prevWinner != null
                ? prevWinner
                : ("A".equalsIgnoreCase(prevWinnerSide) ? match.getTeamA() : ("B".equalsIgnoreCase(prevWinnerSide) ? match.getTeamB() : null));
        if (resolvedPrevWinner != null) {
            SportsAuctionTeam resolvedPrevLoser = (match.getTeamA() != null && resolvedPrevWinner.getId().equals(match.getTeamA().getId()))
                    ? match.getTeamB() : match.getTeamA();
            SportsGroupTeamStanding ws = standingRepo.findByGroupIdAndTeamId(groupId, resolvedPrevWinner.getId());
            if (ws != null) {
                ws.setPlayed(Math.max(0, ws.getPlayed() - 1));
                ws.setWon(Math.max(0, ws.getWon() - 1));
                ws.setPoints(Math.max(0, ws.getPoints() - ptsWin));
                standingRepo.save(ws);
            }
            if (resolvedPrevLoser != null) {
                SportsGroupTeamStanding ls = standingRepo.findByGroupIdAndTeamId(groupId, resolvedPrevLoser.getId());
                if (ls != null) {
                    ls.setPlayed(Math.max(0, ls.getPlayed() - 1));
                    ls.setLost(Math.max(0, ls.getLost() - 1));
                    ls.setPoints(Math.max(0, ls.getPoints() - ptsLoss));
                    standingRepo.save(ls);
                }
            }
        }
    }

    private void updateGroupStandings(SportsTournamentMatch match,
            SportsAuctionTeam winner, SportsAuctionTeam loser, SportsMatchResultRequest req) {
        if (match == null || match.getGroup() == null) return;

        int ptsWin  = Objects.requireNonNullElse(match.getConfig().getPointsForWin(), 2);
        int ptsLoss = Objects.requireNonNullElse(match.getConfig().getPointsForLoss(), 0);

        // Update winner
        if (winner != null) {
            SportsGroupTeamStanding ws = getOrCreateStanding(match.getGroup(), winner);
            if (ws != null) {
                ws.setPlayed(ws.getPlayed() + 1);
                ws.setWon(ws.getWon() + 1);
                ws.setPoints(ws.getPoints() + ptsWin);
                if (req.runsTeamA() != null) updateNRR(ws, winner, match, req);
                standingRepo.save(ws);
            }
        }

        // Update loser
        if (loser != null) {
            SportsGroupTeamStanding ls = getOrCreateStanding(match.getGroup(), loser);
            if (ls != null) {
                ls.setPlayed(ls.getPlayed() + 1);
                ls.setLost(ls.getLost() + 1);
                ls.setPoints(ls.getPoints() + ptsLoss);
                if (req.runsTeamB() != null) updateNRR(ls, loser, match, req);
                standingRepo.save(ls);
            }
        }
    }

    private void updateNRR(SportsGroupTeamStanding standing, SportsAuctionTeam team,
            SportsTournamentMatch match, SportsMatchResultRequest req) {
        if (standing == null || team == null || match == null) return;
        boolean isTeamA = match.getTeamA() != null && team.getId().equals(match.getTeamA().getId());
        int runsFor     = isTeamA ? (req.runsTeamA() != null ? req.runsTeamA() : 0) : (req.runsTeamB() != null ? req.runsTeamB() : 0);
        int runsAgainst = isTeamA ? (req.runsTeamB() != null ? req.runsTeamB() : 0) : (req.runsTeamA() != null ? req.runsTeamA() : 0);

        int ballsA = com.manacommunity.api.sports.util.CricketOversUtils.resolveBalls(
                req.oversTeamAStr(), req.scoreTeamA(), req.oversTeamA());
        int ballsB = com.manacommunity.api.sports.util.CricketOversUtils.resolveBalls(
                req.oversTeamBStr(), req.scoreTeamB(), req.oversTeamB());

        int matchBallsFor = isTeamA ? ballsA : ballsB;
        int matchBallsAgainst = isTeamA ? ballsB : ballsA;

        int existingBallsFor = standing.getBallsFor() != null && standing.getBallsFor() > 0
                ? standing.getBallsFor()
                : Objects.requireNonNullElse(standing.getOversFor(), 0) * 6;
        int existingBallsAgainst = standing.getBallsAgainst() != null && standing.getBallsAgainst() > 0
                ? standing.getBallsAgainst()
                : Objects.requireNonNullElse(standing.getOversAgainst(), 0) * 6;

        int totalBallsFor = existingBallsFor + matchBallsFor;
        int totalBallsAgainst = existingBallsAgainst + matchBallsAgainst;

        standing.setRunsFor(Objects.requireNonNullElse(standing.getRunsFor(), 0) + runsFor);
        standing.setRunsAgainst(Objects.requireNonNullElse(standing.getRunsAgainst(), 0) + runsAgainst);
        standing.setBallsFor(totalBallsFor);
        standing.setBallsAgainst(totalBallsAgainst);
        standing.setOversFor(totalBallsFor / 6);
        standing.setOversAgainst(totalBallsAgainst / 6);

        double trueOversFor = totalBallsFor / 6.0;
        double trueOversAgainst = totalBallsAgainst / 6.0;
        double nrr = (trueOversFor > 0 ? standing.getRunsFor() / trueOversFor : 0.0)
                   - (trueOversAgainst > 0 ? standing.getRunsAgainst() / trueOversAgainst : 0.0);
        standing.setNetRunRate(Math.round(nrr * 1000.0) / 1000.0);
    }

    private void updateGroupStandingsForDraw(SportsTournamentMatch match, SportsMatchResultRequest req) {
        if (match == null || match.getGroup() == null) return;
        int ptsDraw = Objects.requireNonNullElse(match.getConfig().getPointsForDraw(), 1);

        if (match.getTeamA() != null) {
            SportsGroupTeamStanding sa = getOrCreateStanding(match.getGroup(), match.getTeamA());
            if (sa != null) {
                sa.setPlayed(sa.getPlayed() + 1);
                sa.setDrawn(sa.getDrawn() + 1);
                sa.setPoints(sa.getPoints() + ptsDraw);
                if (req.runsTeamA() != null) updateNRR(sa, match.getTeamA(), match, req);
                standingRepo.save(sa);
            }
        }

        if (match.getTeamB() != null) {
            SportsGroupTeamStanding sb = getOrCreateStanding(match.getGroup(), match.getTeamB());
            if (sb != null) {
                sb.setPlayed(sb.getPlayed() + 1);
                sb.setDrawn(sb.getDrawn() + 1);
                sb.setPoints(sb.getPoints() + ptsDraw);
                if (req.runsTeamB() != null) updateNRR(sb, match.getTeamB(), match, req);
                standingRepo.save(sb);
            }
        }
    }

    private void advanceNonAuctionWinner(SportsTournamentMatch next, String winnerName) {
        if (next == null || winnerName == null || winnerName.isBlank()) return;
        String notes = next.getMatchNotes();
        String home = extractNote(notes, "homeName", "");
        String away = extractNote(notes, "awayName", "");
        String group = extractNote(notes, "groupName", "");
        if (isPlaceholder(home)) {
            home = winnerName;
            next.setPlaceholderTeamA(winnerName);
        } else if (isPlaceholder(away)) {
            away = winnerName;
            next.setPlaceholderTeamB(winnerName);
        }
        next.setMatchNotes(String.format("{\"homeName\":\"%s\",\"awayName\":\"%s\",\"groupName\":\"%s\"}",
            home.replace("\"", "'"), away.replace("\"", "'"), group.replace("\"", "'")));
    }

    private boolean isPlaceholder(String name) {
        if (name == null || name.isBlank()) return true;
        String trimmed = name.trim();
        if ("TBD".equalsIgnoreCase(trimmed) || "TBA".equalsIgnoreCase(trimmed) || "dummy".equalsIgnoreCase(trimmed) || "—".equals(trimmed)) return true;
        String upper = trimmed.toUpperCase();
        if (upper.contains("(WINNER)") || upper.startsWith("WINNER OF") || upper.startsWith("LOSER OF")) return true;
        return false;
    }

    private boolean matchesFeederText(String text, SportsTournamentMatch feeder) {
        if (text == null || feeder == null) return false;
        String clean = text.trim().toUpperCase();
        if (feeder.getId() != null && clean.contains(String.valueOf(feeder.getId()))) {
            return true;
        }
        if (feeder.getMatchNumber() != null) {
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\\bMATCH\\s*#?\\s*" + feeder.getMatchNumber() + "\\b");
            if (pattern.matcher(clean).find()) {
                String feederRound = feeder.getRound() != null ? feeder.getRound().name() : "";
                String placeRound = extractRoundKey(clean);
                if (!feederRound.isBlank() && !placeRound.isBlank() && !feederRound.equals(placeRound)) {
                    return false;
                }
                return true;
            }
        }
        return false;
    }

    private String extractRoundKey(String text) {
        if (text == null) return "";
        String upper = text.toUpperCase();
        if (upper.contains("128")) return "ROUND_OF_128";
        if (upper.contains("64")) return "ROUND_OF_64";
        if (upper.contains("32")) return "ROUND_OF_32";
        if (upper.contains("16")) return "ROUND_OF_16";
        if (upper.contains("QUARTER") || upper.contains("QF")) return "QUARTER_FINAL";
        if (upper.contains("SEMI") || upper.contains("SF")) return "SEMI_FINAL";
        if (upper.contains("FINAL") && !upper.contains("SEMI") && !upper.contains("QUARTER")) return "FINAL";
        return "";
    }

    private String extractWinnerFlat(SportsTournamentMatch match) {
        if (match == null) return "";
        String side = match.getWinnerSide();
        boolean winSideA = "A".equalsIgnoreCase(side) || (match.getTeamA() != null && match.getWinner() != null && match.getTeamA().getId().equals(match.getWinner().getId()));
        return extractNote(match.getMatchNotes(), winSideA ? "homeFlat" : "awayFlat", "");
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

    // ═══════════════════════════════════════════════════════════════
    // HELPERS
    // ═══════════════════════════════════════════════════════════════
    private MatchRound roundLabel(int totalRounds, int round) {
        int fromEnd = totalRounds - round;
        return switch (fromEnd) {
            case 0 -> MatchRound.FINAL;
            case 1 -> MatchRound.SEMI_FINAL;
            case 2 -> MatchRound.QUARTER_FINAL;
            case 3 -> MatchRound.ROUND_OF_16;
            case 4 -> MatchRound.ROUND_OF_32;
            default -> MatchRound.ROUND_OF_64;
        };
    }

    private List<SportsTournamentMatch> roundRobinMatchesForGroup(
            SportsTournamentGroup grp, List<SportsAuctionTeam> teams,
            SportsTournamentConfig config, LocalDateTime start, int dur, int brk) {

        List<SportsTournamentMatch> matches = new ArrayList<>();
        if (teams == null || teams.size() < 2) return matches;

        SportsTimeSlotAllocator.Cursor slots = timeSlots.cursor(start, dur, brk);
        List<SportsCourt> venueCourts = courts.courtsFor(config);
        int courtIdx = 0;
        int matchNum = 1;

        // Berger Round-Robin algorithm (Circle Method):
        List<SportsAuctionTeam> pool = new ArrayList<>(teams);
        if (pool.size() % 2 != 0) {
            pool.add(null); // BYE
        }
        int totalSlots = pool.size();
        int rounds = totalSlots - 1;

        for (int round = 0; round < rounds; round++) {
            List<SportsTournamentMatch> roundMatches = new ArrayList<>();
            for (int i = 0; i < totalSlots / 2; i++) {
                SportsAuctionTeam teamA = pool.get(i);
                SportsAuctionTeam teamB = pool.get(totalSlots - 1 - i);

                if (teamA == null || teamB == null) continue; // BYE match skipped

                if (round % 2 != 0) {
                    SportsAuctionTeam tmp = teamA;
                    teamA = teamB;
                    teamB = tmp;
                }

                roundMatches.add(SportsTournamentMatch.builder()
                    .config(config).community(config.getCommunity()).group(grp)
                    .round(MatchRound.GROUP_STAGE).roundNumber(round + 1)
                    .teamA(teamA).teamB(teamB)
                    .durationMinutes(dur).venue(config.getVenue())
                    .status(MatchStatus.SCHEDULED).build());
            }

            // In the final round, make sure Seed 1 vs Seed 2 is the last match of the round (the climax)
            if (round == rounds - 1 && roundMatches.size() > 1) {
                SportsTournamentMatch decider = null;
                for (int m = 0; m < roundMatches.size(); m++) {
                    SportsTournamentMatch mch = roundMatches.get(m);
                    boolean hasSeed1 = (mch.getTeamA() == teams.get(0) || mch.getTeamB() == teams.get(0));
                    boolean hasSeed2 = (teams.size() > 1 && (mch.getTeamA() == teams.get(1) || mch.getTeamB() == teams.get(1)));
                    if (hasSeed1 && hasSeed2) {
                        decider = roundMatches.remove(m);
                        break;
                    }
                }
                if (decider != null) {
                    roundMatches.add(decider); // Add decider at the very end of final round
                }
            }

            for (SportsTournamentMatch m : roundMatches) {
                m.setMatchNumber(matchNum++);
                m.setScheduledAt(slots.next());
                m.setCourt(courts.pick(venueCourts, courtIdx++));
                matches.add(m);
            }

            // Rotate: keep pool[0] fixed, rotate the rest clockwise
            SportsAuctionTeam last = pool.remove(totalSlots - 1);
            pool.add(1, last);
        }

        return matches;
    }

    private static List<SportsAuctionTeam> arrangeBracketSeeds(List<SportsAuctionTeam> teams, int slotCount) {
        if (teams == null || teams.isEmpty()) {
            return new ArrayList<>(Collections.nCopies(slotCount, null));
        }
        if (slotCount <= 2) {
            List<SportsAuctionTeam> list = new ArrayList<>(teams);
            while (list.size() < slotCount) list.add(null);
            return list;
        }

        List<Integer> bracket = new ArrayList<>();
        bracket.add(1);
        bracket.add(2);

        while (bracket.size() < slotCount) {
            int nextSum = bracket.size() * 2 + 1;
            List<Integer> nextBracket = new ArrayList<>();
            for (int i = 0; i < bracket.size(); i += 2) {
                int a = bracket.get(i);
                int b = bracket.get(i + 1);
                nextBracket.add(a);
                nextBracket.add(nextSum - a);
                nextBracket.add(b);
                nextBracket.add(nextSum - b);
            }
            bracket = nextBracket;
        }

        List<SportsAuctionTeam> ordered = new ArrayList<>(Collections.nCopies(slotCount, null));
        for (int slot = 0; slot < slotCount; slot++) {
            int seed = bracket.get(slot);
            if (seed <= teams.size()) {
                ordered.set(slot, teams.get(seed - 1));
            }
        }
        return ordered;
    }

    private List<SportsTournamentMatch> pairSwissRound(
            SportsTournamentConfig config, List<SportsAuctionTeam> teams,
            int roundNum, LocalDateTime start, int dur, int brk) {

        List<SportsTournamentMatch> matches = new ArrayList<>();
        SportsTimeSlotAllocator.Cursor slots = timeSlots.cursor(start, dur, brk);
        List<SportsCourt> venueCourts = courts.courtsFor(config);
        int courtIdx = 0;
        for (int i = 0; i + 1 < teams.size(); i += 2) {
            matches.add(SportsTournamentMatch.builder()
                .config(config).community(config.getCommunity()).round(MatchRound.SWISS_ROUND)
                .roundNumber(roundNum).swissRoundNumber(roundNum)
                .matchNumber(i / 2 + 1).bracketSlot(i / 2)
                .teamA(teams.get(i)).teamB(teams.get(i + 1))
                .scheduledAt(slots.next()).durationMinutes(dur).venue(config.getVenue())
                .court(courts.pick(venueCourts, courtIdx++))
                .status(MatchStatus.SCHEDULED).build());
        }
        return matches;
    }

    private List<SportsAuctionTeam> swissPairNoRematches(
            List<SportsAuctionTeam> sorted, Set<String> playedPairs) {

        List<SportsAuctionTeam> result = new ArrayList<>();
        boolean[] used = new boolean[sorted.size()];

        for (int i = 0; i < sorted.size(); i++) {
            if (used[i]) continue;
            for (int j = i + 1; j < sorted.size(); j++) {
                if (used[j]) continue;
                String key = Math.min(sorted.get(i).getId(), sorted.get(j).getId()) + "-"
                           + Math.max(sorted.get(i).getId(), sorted.get(j).getId());
                if (!playedPairs.contains(key)) {
                    result.add(sorted.get(i));
                    result.add(sorted.get(j));
                    used[i] = used[j] = true;
                    break;
                }
            }
        }
        return result;
    }

    private SportsTournamentMatch buildPlayoffMatch(
            SportsTournamentConfig config, MatchRound round,
            int roundNum, LocalDateTime at, int dur,
            List<SportsCourt> venueCourts, int courtIndex) {
        return SportsTournamentMatch.builder()
            .config(config).community(config.getCommunity()).round(round).roundNumber(roundNum).matchNumber(1)
            .scheduledAt(at).durationMinutes(dur).venue(config.getVenue())
            .court(courts.pick(venueCourts, courtIndex))
            .status(MatchStatus.SCHEDULED).build();
    }

    private void wireKnockoutLinks(List<SportsTournamentMatch> matches) {
        // Group by roundNumber
        Map<Integer, List<SportsTournamentMatch>> byRound = matches.stream()
            .collect(Collectors.groupingBy(SportsTournamentMatch::getRoundNumber));

        byRound.forEach((round, rMatches) -> {
            List<SportsTournamentMatch> nextRound = byRound.get(round + 1);
            if (nextRound == null) return;
            for (int i = 0; i < rMatches.size(); i++) {
                SportsTournamentMatch current = rMatches.get(i);
                SportsTournamentMatch next    = nextRound.get(i / 2);
                current.setWinnerFeedFromMatchA(
                    (i % 2 == 0) ? current.getId() : current.getWinnerFeedFromMatchA());
                // Links wired after DB save so IDs are available
            }
        });
    }
}
