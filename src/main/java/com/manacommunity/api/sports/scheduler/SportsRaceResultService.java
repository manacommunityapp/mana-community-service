package com.manacommunity.api.sports.scheduler;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.RaceStatus;


import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.sports.dto.SportsRaceResultRequest;
import com.manacommunity.api.sports.dto.SportsRaceResultResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsRaceResultRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsRaceResultService {

    private final SportsRaceResultRepository raceRepo;
    private final SportsTournamentMatchRepository matchRepo;
    private final SportsAuctionPlayerRepository playerRepo;
    private final SportsAuctionTeamRepository teamRepo;
    private final SportsAuctionConfigRepository auctionConfigRepo;
    private final ObjectMapper objectMapper;
    private final SportsBracketGenerator bracketGenerator;
    private final SportsTournamentResultNotifier resultNotifier;

    @Transactional
    public SportsRaceResultResponse recordResult(SportsRaceResultRequest req) {
        SportsTournamentMatch match = matchRepo.findById(req.matchId())
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", req.matchId()));

        SportsAuctionTeam team = req.teamId() != null
            ? teamRepo.findById(req.teamId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", req.teamId()))
            : null;
        if (team != null) requireSameCommunity(match, team.getCommunity(), team.getTeamName());

        SportsAuctionPlayer player = athlete(req.playerId(), team, match);
        requireSameCommunity(match, player.getCommunity(), player.getPlayerName());
        if (team == null) team = player.getAssignedTeam();

        if (match.getStatus() != MatchStatus.LIVE) {
            match.setStatus(MatchStatus.LIVE);
            if (match.getStartedAt() == null) match.setStartedAt(java.time.LocalDateTime.now());
            matchRepo.save(match);
        }

        String splitTimesJson = null;
        if (req.splitTimes() != null && !req.splitTimes().isEmpty()) {
            try {
                splitTimesJson = objectMapper.writeValueAsString(req.splitTimes());
            } catch (Exception e) {
                log.warn("Failed to serialize split times", e);
            }
        }

        Long personalBest = getPersonalBest(player.getId());
        boolean isPB = req.finishTimeMillis() != null && personalBest != null
            && req.finishTimeMillis() < personalBest;
        if (req.finishTimeMillis() != null && (personalBest == null || req.finishTimeMillis() < personalBest)) {
            personalBest = req.finishTimeMillis();
        }

        SportsRaceResult result = SportsRaceResult.builder()
            .match(match)
            .player(player)
            .team(team)
            .heatNumber(req.heatNumber())
            .laneNumber(req.laneNumber())
            .finishTimeMillis(req.finishTimeMillis())
            .formattedTime(req.formattedTime() != null ? req.formattedTime() : formatTime(req.finishTimeMillis()))
            .raceStatus(req.raceStatus() != null ? RaceStatus.valueOf(req.raceStatus()) : RaceStatus.FINISHED)
            .personalBestMillis(personalBest)
            .isPersonalBest(isPB)
            .splitTimes(splitTimesJson)
            .notes(req.notes())
            .build();

        result = raceRepo.save(result);
        updateRanks(req.matchId());

        result = raceRepo.findById(result.getId()).orElse(result);
        return toResponse(result);
    }

    /**
     * Everyone who can be given a time: the entrants of the match's event, the match's own two sides
     * first. Entrants are teams, with or without players, and confirmed players not yet in a team.
     */
    @Transactional(readOnly = true)
    public List<SportsRaceAthleteResponse> getAthletes(Long matchId, LoggedInUserService.ResolvedUser viewer) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        if (viewer != null && !viewer.superAdmin() && match.getCommunity() != null
                && !Objects.equals(match.getCommunity().getId(), viewer.communityId())) {
            throw new AccessDeniedException("This match belongs to another community.");
        }
        Long eventId = match.getConfig() != null && match.getConfig().getEvent() != null
            ? match.getConfig().getEvent().getId() : null;
        SportsAuctionConfig auction = eventId != null
            ? auctionConfigRepo.findByEventId(eventId).orElse(null) : null;

        Map<Long, SportsAuctionTeam> teams = new LinkedHashMap<>();
        addTeam(teams, match.getTeamA());
        addTeam(teams, match.getTeamB());
        if (eventId != null) {
            teamRepo.findByEventIdOrderByTeamName(eventId).forEach(t -> addTeam(teams, t));
        }
        if (auction != null) {
            teamRepo.findByConfigIdOrderByTeamName(auction.getId()).forEach(t -> addTeam(teams, t));
        }

        Map<Long, List<SportsAuctionPlayer>> rosters = teams.isEmpty() ? Map.of()
            : playerRepo.findByAssignedTeamIdIn(teams.keySet()).stream()
                .filter(SportsRaceResultService::isActive)
                .collect(Collectors.groupingBy(p -> p.getAssignedTeam().getId()));

        List<SportsRaceAthleteResponse> athletes = new ArrayList<>();
        for (SportsAuctionTeam team : teams.values()) {
            List<SportsAuctionPlayer> roster = rosters.getOrDefault(team.getId(), List.of());
            if (roster.isEmpty()) {
                athletes.add(new SportsRaceAthleteResponse(null, team.getId(), team.getTeamName(), team.getTeamName()));
            }
            roster.forEach(p -> athletes.add(
                new SportsRaceAthleteResponse(p.getId(), team.getId(), p.getPlayerName(), team.getTeamName())));
        }

        if (auction != null) {
            playerRepo.findByConfigId(auction.getId()).stream()
                .filter(SportsRaceResultService::isActive)
                .filter(p -> p.getAssignedTeam() == null)
                .forEach(p -> addUnassigned(athletes, p));
        }
        return athletes;
    }

    private static void addTeam(Map<Long, SportsAuctionTeam> teams, SportsAuctionTeam team) {
        if (team == null || team.getId() == null || team.getTeamName() == null) return;
        String name = team.getTeamName().trim();
        if (name.equalsIgnoreCase("BYE") || name.equalsIgnoreCase("TBD")) return;
        teams.putIfAbsent(team.getId(), team);
    }

    /** A one-person team named after a player is the same entrant, so the two become one entry. */
    private static void addUnassigned(List<SportsRaceAthleteResponse> athletes, SportsAuctionPlayer player) {
        for (int i = 0; i < athletes.size(); i++) {
            SportsRaceAthleteResponse entry = athletes.get(i);
            if (entry.playerId() == null && entry.name().equalsIgnoreCase(player.getPlayerName())) {
                athletes.set(i, new SportsRaceAthleteResponse(
                    player.getId(), entry.teamId(), entry.name(), entry.teamName()));
                return;
            }
        }
        athletes.add(new SportsRaceAthleteResponse(player.getId(), null, player.getPlayerName(), null));
    }

    private static boolean isActive(SportsAuctionPlayer player) {
        return player.getStatus() != SportsAuctionPlayer.PlayerStatus.WITHDRAWN;
    }

    /** The named player, or for an entrant known only as a team, that team's player. */
    private SportsAuctionPlayer athlete(Long playerId, SportsAuctionTeam team, SportsTournamentMatch match) {
        if (playerId != null) {
            return playerRepo.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        }
        if (team == null) throw new InvalidInputException("Choose an athlete for this result.");

        return playerRepo.findByAssignedTeamIdIn(List.of(team.getId())).stream()
            .filter(SportsRaceResultService::isActive)
            .findFirst()
            .orElseGet(() -> playerRepo.save(SportsAuctionPlayer.builder()
                .config(team.getConfig())
                .community(match.getCommunity())
                .category("GENERAL")
                .playerName(team.getTeamName())
                .status(SportsAuctionPlayer.PlayerStatus.SOLD)
                // Required columns; a race entrant was never up for auction.
                .basePrice(0)
                .queueOrder(0)
                .assignedTeam(team)
                .build()));
    }

    private static void requireSameCommunity(SportsTournamentMatch match, Community community, String who) {
        if (match.getCommunity() != null && community != null
                && !Objects.equals(match.getCommunity().getId(), community.getId())) {
            throw new InvalidInputException(who + " is not entered in this race.");
        }
    }

    @Transactional(readOnly = true)
    public List<SportsRaceResultResponse> getResults(Long matchId) {
        return raceRepo.findByMatchIdOrderByOverallRankAsc(matchId).stream()
            .map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<SportsRaceResultResponse> getHeatResults(Long matchId, Integer heatNumber) {
        return raceRepo.findByMatchIdAndHeatNumberOrderByHeatRankAsc(matchId, heatNumber).stream()
            .map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<SportsRaceResultResponse> getPlayerRaceHistory(Long playerId) {
        return raceRepo.findByPlayerIdOrderByCreatedAtDesc(playerId).stream()
            .map(this::toResponse).toList();
    }

    @Transactional
    public void updateRanks(Long matchId) {
        List<SportsRaceResult> all = raceRepo.findByMatchIdOrderByOverallRankAsc(matchId);

        List<SportsRaceResult> finished = all.stream()
            .filter(r -> r.getRaceStatus() == RaceStatus.FINISHED && r.getFinishTimeMillis() != null)
            .sorted(Comparator.comparingLong(SportsRaceResult::getFinishTimeMillis))
            .toList();

        for (int i = 0; i < finished.size(); i++) {
            finished.get(i).setOverallRank(i + 1);
        }

        Map<Integer, List<SportsRaceResult>> byHeat = all.stream()
            .filter(r -> r.getHeatNumber() != null && r.getRaceStatus() == RaceStatus.FINISHED && r.getFinishTimeMillis() != null)
            .sorted(Comparator.comparingLong(SportsRaceResult::getFinishTimeMillis))
            .collect(Collectors.groupingBy(SportsRaceResult::getHeatNumber, LinkedHashMap::new, Collectors.toList()));

        byHeat.forEach((heat, results) -> {
            for (int i = 0; i < results.size(); i++) {
                results.get(i).setHeatRank(i + 1);
            }
        });

        raceRepo.saveAll(all);
    }

    private Long getPersonalBest(Long playerId) {
        return raceRepo.findByPlayerIdOrderByCreatedAtDesc(playerId).stream()
            .filter(r -> r.getRaceStatus() == RaceStatus.FINISHED && r.getFinishTimeMillis() != null)
            .map(SportsRaceResult::getFinishTimeMillis)
            .min(Long::compareTo)
            .orElse(null);
    }

    private String formatTime(Long millis) {
        if (millis == null) return null;
        long totalSeconds = millis / 1000;
        long ms = millis % 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        if (minutes > 0) {
            return String.format("%d:%02d.%03d", minutes, seconds, ms);
        }
        return String.format("%d.%03d", seconds, ms);
    }

    private SportsRaceResultResponse toResponse(SportsRaceResult r) {
        List<String> splits = null;
        if (r.getSplitTimes() != null) {
            try {
                splits = objectMapper.readValue(r.getSplitTimes(), new TypeReference<>() {});
            } catch (Exception e) {
                log.warn("Failed to parse split times", e);
            }
        }
        return new SportsRaceResultResponse(
            r.getId(),
            r.getMatch().getId(),
            r.getPlayer().getId(),
            r.getPlayer().getPlayerName(),
            r.getTeam() != null ? r.getTeam().getId() : null,
            r.getTeam() != null ? r.getTeam().getTeamName() : null,
            r.getHeatNumber(),
            r.getLaneNumber(),
            r.getFinishTimeMillis(),
            r.getFormattedTime(),
            r.getRaceStatus() != null ? r.getRaceStatus().name() : null,
            r.getOverallRank(),
            r.getHeatRank(),
            r.getPersonalBestMillis(),
            r.getIsPersonalBest(),
            splits,
            r.getNotes()
        );
    }

    @Transactional
    public SportsTournamentMatch completeRace(Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        updateRanks(matchId);
        List<SportsRaceResult> results = raceRepo.findByMatchIdOrderByOverallRankAsc(matchId);
        SportsRaceResult first = results.stream()
            .filter(r -> r.getOverallRank() != null && r.getOverallRank() == 1)
            .findFirst()
            .orElse(null);

        match.setStatus(MatchStatus.COMPLETED);
        match.setCompletedAt(java.time.LocalDateTime.now());
        if (first != null) {
            if (first.getTeam() != null) match.setWinner(first.getTeam());
            if (first.getPlayer() != null) match.setWinnerName(first.getPlayer().getPlayerName());
            match.setWinMargin("Time: " + first.getFormattedTime());
            match.setScoreTeamA(first.getFormattedTime());
        }
        SportsTournamentMatch saved = matchRepo.save(match);
        try {
            bracketGenerator.applyResult(new SportsMatchResultRequest(
                saved.getId(),
                saved.getWinner() != null ? saved.getWinner().getId() : null,
                saved.getScoreTeamA(),
                saved.getScoreTeamB(),
                saved.getWinMargin(),
                null, null, null, null,
                saved.getWinnerName(),
                null
            ));
            resultNotifier.notifyMatchResult(saved.getId());
        } catch (Exception ex) {
            log.warn("Failed to advance bracket or notify on race completion: {}", ex.getMessage());
        }
        return saved;
    }
}
