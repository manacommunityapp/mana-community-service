package com.manacommunity.api.sports.scheduler;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.dto.GroupAssignmentRequest;
import com.manacommunity.api.sports.dto.SportsTournamentGroupResponse;
import com.manacommunity.api.sports.dto.RoundResponse;
import com.manacommunity.api.sports.dto.StandingResponse;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.model.SportsVenue;
import com.manacommunity.api.sports.repository.SportsVenueRepository;


import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Orchestrator/facade for tournament scheduling. Holds the focused collaborators
 * (validation, seeding, bracket generation, court/time allocation, persistence,
 * notifications) and exposes the public API the controller depends on, delegating
 * the work. Response mapping and simple reads live here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SportsTournamentSchedulerService {

    // ── Collaborators (the segregated services) ───────────────────────
    private final SportsRegistrationValidator       registrationValidator;
    private final SportsSeedingService              seedingService;
    private final SportsBracketGenerator            bracketGenerator;
    private final SportsMatchPersistenceService     matchPersistence;
    private final SportsSchedulerNotificationService notificationService;
    private final SportsTournamentResultNotifier     resultNotifier;

    // ── Repositories used for read/response mapping only ──────────────
    private final SportsTournamentConfigRepository  configRepo;
    private final SportsTournamentGroupRepository   groupRepo;
    private final SportsTournamentMatchRepository   matchRepo;
    private final SportsMatchResultRepository       matchResultRepo;
    private final SportsGroupTeamStandingRepository standingRepo;
    private final SportsVenueRepository             venueRepo;
    private final SportsCourtRepository             courtRepo;
    private final SportsAuctionTeamRepository       teamRepo;
    private final com.manacommunity.api.sports.repository.SportsAuctionConfigRepository auctionConfigRepo;
    private final SportsEventRepository             eventRepo;
    private final TournamentStageService            stageService;
    private final SportsScheduleVersionRepository   versionRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SportsAuctionPlayerRepository             playerRepo;

    public List<Map<String, Object>> getConfigTeams(Long configId) {
        if (configId == null) {
            return java.util.Collections.emptyList();
        }
        SportsTournamentConfig config = configRepo.findById(configId)
                .or(() -> configRepo.findByEventId(configId).stream().findFirst())
                .orElse(null);

        List<SportsAuctionTeam> teams = java.util.Collections.emptyList();
        if (config != null) {
            teams = teamRepo.findByConfigIdOrderByTeamName(config.getId());
        }

        if (teams.isEmpty()) {
            Long eventId = (config != null && config.getEvent() != null) ? config.getEvent().getId() : configId;
            teams = teamRepo.findByEventIdOrderByTeamName(eventId);
            if (teams.isEmpty()) {
                var ac = auctionConfigRepo.findByEventId(eventId).orElse(null);
                if (ac != null) {
                    teams = teamRepo.findByConfigIdOrderByTeamName(ac.getId());
                }
            }
        }

        java.util.Map<Long, String> teamGroupMap = new java.util.HashMap<>();
        java.util.Map<Long, Integer> teamRankMap = new java.util.HashMap<>();
        java.util.Map<Long, Integer> teamPointsMap = new java.util.HashMap<>();
        java.util.Map<Long, Integer> teamPlayedMap = new java.util.HashMap<>();
        if (config != null) {
            List<SportsTournamentGroup> groups = groupRepo.findByConfigIdOrderByGroupOrder(config.getId());
            for (SportsTournamentGroup g : groups) {
                List<SportsGroupTeamStanding> standings = standingRepo.findByGroupIdOrderByPointsDescNetRunRateDesc(g.getId());
                for (int idx = 0; idx < standings.size(); idx++) {
                    SportsGroupTeamStanding s = standings.get(idx);
                    if (s.getTeam() != null && s.getTeam().getId() != null) {
                        Long tid = s.getTeam().getId();
                        teamGroupMap.put(tid, g.getGroupName());
                        teamRankMap.put(tid, idx + 1);
                        teamPointsMap.put(tid, s.getPoints());
                        teamPlayedMap.put(tid, s.getPlayed());
                    }
                }
            }
        }

        java.util.Map<Long, List<Map<String, Object>>> playersByTeam = new java.util.HashMap<>(loadRosterPlayersByTeam(teams));
        ensureCaptainRosterEntries(teams, playersByTeam);

        return teams.stream().map(t -> {
            String captainName = com.manacommunity.api.sports.util.AuctionCaptains.resolveCaptainName(t);
            java.util.Map<String, Object> map = new java.util.HashMap<>();
            map.put("id", t.getId());
            map.put("teamId", t.getId());
            map.put("name", t.getTeamName());
            map.put("teamName", t.getTeamName());
            map.put("color", t.getColorHex() != null ? t.getColorHex() : "#3b82f6");
            map.put("colorHex", t.getColorHex() != null ? t.getColorHex() : "#3b82f6");
            map.put("group", teamGroupMap.getOrDefault(t.getId(), "UNASSIGNED"));
            map.put("groupRank", teamRankMap.get(t.getId()));
            map.put("groupPoints", teamPointsMap.get(t.getId()));
            map.put("groupPlayed", teamPlayedMap.get(t.getId()));
            map.put("ownerName", t.getOwnerName() != null ? t.getOwnerName() : "");
            map.put("captainName", captainName != null ? captainName : "");
            map.put("captainUserId", t.getCaptainUser() != null ? t.getCaptainUser().getId() : null);
            map.put("players", playersByTeam.getOrDefault(t.getId(), List.of()));
            return map;
        }).toList();
    }

    /**
     * Captains lead their teams outside the auction pool, so completed/non-auction teams may not
     * yet have a row for the captain in {@code sports_auction_player}. Create one on demand when
     * no auction is actively in progress so captains can be selected in Cricket scoring dropdowns.
     */
    private void ensureCaptainRosterEntries(
            List<SportsAuctionTeam> teams,
            java.util.Map<Long, List<Map<String, Object>>> playersByTeam) {
        if (playerRepo == null || teams == null || teams.isEmpty()) {
            return;
        }
        for (SportsAuctionTeam team : teams) {
            if (team == null || team.getId() == null) continue;
            SportsAuctionConfig auctionConfig = team.getConfig();
            if (auctionConfig != null && auctionConfig.getStatus() != null
                    && auctionConfig.getStatus() != SportsAuctionConfig.AuctionStatus.COMPLETED) {
                continue;
            }
            String captainName = com.manacommunity.api.sports.util.AuctionCaptains.resolveCaptainName(team);
            if (captainName == null || captainName.isBlank()) continue;

            List<Map<String, Object>> existingRoster = new java.util.ArrayList<>(
                    playersByTeam.getOrDefault(team.getId(), List.of()));
            String normalizedCaptain = captainName.trim().replaceAll("\\s+", " ").toLowerCase();
            boolean alreadyInRoster = existingRoster.stream().anyMatch(p -> {
                Object rawName = p.get("name") != null ? p.get("name") : p.get("playerName");
                return rawName != null
                        && rawName.toString().trim().replaceAll("\\s+", " ").toLowerCase().equals(normalizedCaptain);
            });
            if (alreadyInRoster) continue;

            com.manacommunity.api.model.Community community = auctionConfig != null ? auctionConfig.getCommunity() : null;
            SportsAuctionPlayer captainPlayer = SportsAuctionPlayer.builder()
                    .config(auctionConfig)
                    .community(community)
                    .user(team.getCaptainUser())
                    .playerName(captainName)
                    .category("CAPTAIN")
                    .playerRole("Captain")
                    .status(SportsAuctionPlayer.PlayerStatus.SOLD)
                    .basePrice(0)
                    .soldPrice(0L)
                    .queueOrder(0)
                    .assignedTeam(team)
                    .build();
            try {
                SportsAuctionPlayer saved = playerRepo.save(captainPlayer);
                if (saved != null && saved.getId() != null) {
                    existingRoster.add(0, toConfigTeamPlayerMap(saved));
                    playersByTeam.put(team.getId(), existingRoster);
                }
            } catch (Exception ex) {
                log.warn("Could not auto-add captain roster player for teamId={}: {}", team.getId(), ex.getMessage());
            }
        }
    }

    /**
     * Batch-loads active (non-withdrawn) roster players grouped by assigned team id
     * so live scoring and scorecard entry UIs receive each team's player list in one query.
     */
    private java.util.Map<Long, List<Map<String, Object>>> loadRosterPlayersByTeam(List<SportsAuctionTeam> teams) {
        if (playerRepo == null || teams == null || teams.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        List<Long> teamIds = teams.stream()
                .map(SportsAuctionTeam::getId)
                .filter(Objects::nonNull)
                .toList();
        if (teamIds.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        return playerRepo.findByAssignedTeamIdIn(teamIds).stream()
                .filter(p -> p.getAssignedTeam() != null && p.getAssignedTeam().getId() != null)
                .filter(p -> p.getStatus() != SportsAuctionPlayer.PlayerStatus.WITHDRAWN)
                .sorted(java.util.Comparator
                        .comparing(SportsAuctionPlayer::getQueueOrder, java.util.Comparator.nullsLast(Integer::compareTo))
                        .thenComparing(SportsAuctionPlayer::getId, java.util.Comparator.nullsLast(Long::compareTo)))
                .collect(Collectors.groupingBy(
                        p -> p.getAssignedTeam().getId(),
                        Collectors.mapping(this::toConfigTeamPlayerMap, Collectors.toList())
                ));
    }

    private Map<String, Object> toConfigTeamPlayerMap(SportsAuctionPlayer p) {
        java.util.Map<String, Object> pm = new java.util.HashMap<>();
        pm.put("id", p.getId());
        pm.put("playerId", p.getId());
        pm.put("name", p.getPlayerName());
        pm.put("playerName", p.getPlayerName());
        pm.put("role", p.getPlayerRole());
        pm.put("playerRole", p.getPlayerRole());
        pm.put("category", p.getCategory());
        pm.put("age", p.getAge());
        pm.put("rating", p.getRating());
        pm.put("statsJson", p.getStatsJson());
        pm.put("soldPrice", p.getSoldPrice());
        pm.put("status", p.getStatus() != null ? p.getStatus().name() : null);
        return pm;
    }

    // ═══════════════════════════════════════════════════════════════
    // ENTRY POINT — builds config + schedule from request
    // ═══════════════════════════════════════════════════════════════
    @Transactional
    public SportsTournamentScheduleResponse createTournamentSchedule(
            SportsTournamentConfigRequest req, Long adminUserId) {

        // Validate teams
        List<SportsAuctionTeam> teams = registrationValidator.validateTeams(req);

        // Persist config (DRAFT)
        SportsTournamentConfig config = matchPersistence.saveTournamentConfig(req, adminUserId);
        log.info("SportsTournament config saved: [{}] type={}", config.getTournamentName(), config.getTournamentType());

        // Seed if required
        if (Boolean.TRUE.equals(req.hasSeeding())) {
            teams = seedingService.seed(teams, req.sportId(), req.communityId(), "CURRENT");
        }

        // Generate + persist schedule
        List<SportsTournamentMatch> matches = bracketGenerator.generate(config, teams);
        List<SportsTournamentMatch> savedMatches = matchRepo.saveAll(matches);
        matchPersistence.wireAndSaveKnockoutLinks(savedMatches);
        log.info("Generated {} matches for tournament [{}]", savedMatches.size(), config.getTournamentName());
        return buildResponse(config);
    }

    public SportsTournamentScheduleResponse getSchedule(Long configId) {
        if (configId == null) {
            return new SportsTournamentScheduleResponse(0L, "Tournament", "ROUND_ROBIN", 0, 0, 0, java.time.LocalDate.now(), java.time.LocalDate.now(), List.of(), List.of(), List.of());
        }
        SportsTournamentConfig config = configRepo.findById(configId)
                .or(() -> configRepo.findByEventId(configId).stream().findFirst())
                .orElse(null);

        if (config == null) {
            var eventOpt = eventRepo.findById(configId);
            if (eventOpt.isPresent()) {
                var event = eventOpt.get();
                return new SportsTournamentScheduleResponse(
                    configId,
                    event.getName() != null ? event.getName() : "Event #" + configId,
                    "ROUND_ROBIN",
                    0, 0, 0,
                    event.getEventDateStart() != null ? event.getEventDateStart() : java.time.LocalDate.now(),
                    event.getEventDateEnd() != null ? event.getEventDateEnd() : java.time.LocalDate.now(),
                    List.of(),
                    List.of(),
                    List.of()
                );
            }
            return new SportsTournamentScheduleResponse(
                configId,
                "Tournament #" + configId,
                "ROUND_ROBIN",
                0, 0, 0,
                java.time.LocalDate.now(),
                java.time.LocalDate.now(),
                List.of(),
                List.of(),
                List.of()
            );
        }
        return buildResponse(config);
    }

    @Transactional
    public SportsTournamentMatch rescheduleMatch(Long matchId, String scheduledAtStr, String venue) {
        return rescheduleMatch(matchId, scheduledAtStr, venue, null);
    }

    @Transactional
    public SportsTournamentMatch rescheduleMatch(Long matchId, String scheduledAtStr, String venue, String court) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        LocalDateTime scheduledAt = parseDateTime(scheduledAtStr);

        com.manacommunity.api.sports.model.SportsVenue newVenue = null;
        if (venue != null && !venue.isBlank()) {
            try {
                Long venueId = Long.parseLong(venue);
                newVenue = venueRepo.findById(venueId).orElseThrow(() -> new ResourceNotFoundException("Venue", venueId));
            } catch (NumberFormatException e) {
                log.debug("Non-numeric venue value '{}', treating as legacy string venue", venue);
            }
        }
        SportsCourt newCourt = null;
        if (court != null && !court.isBlank()) {
            try {
                Long courtId = Long.parseLong(court);
                newCourt = courtRepo.findById(courtId).orElse(null);
            } catch (NumberFormatException e) {
                log.debug("Non-numeric court value '{}', ignored", court);
            }
        }

        if (stageService != null) {
            return stageService.rescheduleMatchTransactional(
                    matchId, scheduledAt, newVenue, newCourt, "Rescheduled match slot", "scheduler");
        }

        if (match.getStatus() == MatchStatus.COMPLETED || match.getStatus() == MatchStatus.CANCELLED
                || match.getStatus() == MatchStatus.BYE || match.getStatus() == MatchStatus.AUTO_ADVANCED) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "Cannot reschedule match in terminal status " + match.getStatus());
        }
        match.setScheduledAt(scheduledAt);
        if (newVenue != null) match.setVenue(newVenue);
        if (newCourt != null) match.setCourt(newCourt);
        return matchRepo.save(match);
    }

    @Transactional
    public SportsMatchResponse updateKnockoutMatchParticipants(
            Long matchId,
            SportsMatchParticipantsUpdateRequest request) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));

        if (request == null || (request.teamAId() == null && request.teamBId() == null)) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "Select at least one team or player to assign");
        }

        MatchStatus status = match.getStatus();
        boolean preMatchStatus = status == MatchStatus.DRAFT || status == MatchStatus.PUBLISHED
                || status == MatchStatus.SCHEDULED || status == MatchStatus.CONFIRMED
                || status == MatchStatus.POSTPONED || status == MatchStatus.RESCHEDULED;
        boolean liveBeforeScoring = status == MatchStatus.LIVE && hasZeroRecordedScore(match);
        if (!preMatchStatus && !liveBeforeScoring) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "Participants cannot be changed after scoring has started or the match has ended");
        }

        Long configId = match.getConfig() != null ? match.getConfig().getId() : null;
        java.util.Set<Long> eligibleTeamIds = getConfigTeams(configId).stream()
                .map(team -> team.get("id"))
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .map(Number::longValue)
                .collect(java.util.stream.Collectors.toSet());

        SportsAuctionTeam resolvedTeamA = match.getTeamA();
        if (request.teamAId() != null) {
            if (!eligibleTeamIds.isEmpty() && !eligibleTeamIds.contains(request.teamAId())) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "First participant must belong to this tournament");
            }
            resolvedTeamA = teamRepo.findById(request.teamAId())
                    .orElseThrow(() -> new ResourceNotFoundException("Team", request.teamAId()));
            validateAssignableTeam(resolvedTeamA, "First participant");
        }

        SportsAuctionTeam resolvedTeamB = match.getTeamB();
        if (request.teamBId() != null) {
            if (!eligibleTeamIds.isEmpty() && !eligibleTeamIds.contains(request.teamBId())) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "Second participant must belong to this tournament");
            }
            resolvedTeamB = teamRepo.findById(request.teamBId())
                    .orElseThrow(() -> new ResourceNotFoundException("Team", request.teamBId()));
            validateAssignableTeam(resolvedTeamB, "Second participant");
        }

        if (resolvedTeamA != null && resolvedTeamB != null
                && Objects.equals(resolvedTeamA.getId(), resolvedTeamB.getId())) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "A team or player cannot be assigned to both sides of a match");
        }

        if (!Boolean.TRUE.equals(request.allowDuplicateInRound()) && configId != null && match.getRound() != null) {
            Long currentMatchId = match.getId();
            MatchRound currentMatchRound = match.getRound();
            Long checkTeamAId = request.teamAId();
            Long checkTeamBId = request.teamBId();
            boolean participantAlreadyScheduledThisRound = matchRepo.findByConfigId(configId).stream()
                    .filter(other -> !currentMatchId.equals(other.getId()) && other.getRound() == currentMatchRound)
                    .filter(other -> other.getStatus() != MatchStatus.BYE
                            && other.getStatus() != MatchStatus.AUTO_ADVANCED
                            && other.getStatus() != MatchStatus.CANCELLED)
                    .anyMatch(other -> {
                        Long otherA = other.getTeamA() != null ? other.getTeamA().getId() : null;
                        Long otherB = other.getTeamB() != null ? other.getTeamB().getId() : null;
                        return (checkTeamAId != null && (checkTeamAId.equals(otherA) || checkTeamAId.equals(otherB)))
                                || (checkTeamBId != null && (checkTeamBId.equals(otherA) || checkTeamBId.equals(otherB)));
                    });
            if (participantAlreadyScheduledThisRound) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "A selected participant is already assigned to another match in this round. Enable override if intentional.");
            }
        }

        if (request.scheduledAt() != null && !request.scheduledAt().isBlank()) {
            LocalDateTime requestedSchedule = parseDateTime(request.scheduledAt());
            if (!Objects.equals(requestedSchedule, match.getScheduledAt())) {
                match = rescheduleMatch(matchId, request.scheduledAt(), null, null);
            }
        }

        if (request.teamAId() != null) {
            match.setTeamA(resolvedTeamA);
            match.setPlaceholderTeamA(null);
        }
        if (request.teamBId() != null) {
            match.setTeamB(resolvedTeamB);
            match.setPlaceholderTeamB(null);
        }

        // Clear stale toss if the previously tossed side was replaced with another team
        if (match.getTossWinner() != null) {
            Long tossId = match.getTossWinner().getId();
            boolean stillInMatch = (resolvedTeamA != null && Objects.equals(tossId, resolvedTeamA.getId()))
                    || (resolvedTeamB != null && Objects.equals(tossId, resolvedTeamB.getId()));
            if (!stillInMatch) {
                match.setTossWinner(null);
                match.setTossDecision(null);
            }
        }

        syncMatchNotesAfterParticipantUpdate(match, resolvedTeamA, resolvedTeamB, request.teamAId() != null, request.teamBId() != null);
        return toMatchResponse(matchRepo.save(match));
    }

    private void validateAssignableTeam(SportsAuctionTeam team, String label) {
        String name = team != null && team.getTeamName() != null ? team.getTeamName().trim() : "";
        if (name.isBlank() || isPlaceholder(name) || "BYE".equalsIgnoreCase(name)) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    label + " must be a real registered player or team, not a placeholder");
        }
    }

    private boolean hasZeroRecordedScore(SportsTournamentMatch match) {
        if (match.getWinner() != null || (match.getWinnerName() != null && !match.getWinnerName().isBlank())) {
            return false;
        }
        return isEmptyOrZeroScore(match.getScoreTeamA()) && isEmptyOrZeroScore(match.getScoreTeamB());
    }

    private boolean isEmptyOrZeroScore(String score) {
        if (score == null || score.isBlank()) return true;
        String trimmed = score.trim();
        return "0".equals(trimmed) || "0-0".equals(trimmed) || "0/0".equals(trimmed);
    }

    private void syncMatchNotesAfterParticipantUpdate(
            SportsTournamentMatch match,
            SportsAuctionTeam teamA,
            SportsAuctionTeam teamB,
            boolean updatedA,
            boolean updatedB) {
        String notes = match.getMatchNotes();
        String home = updatedA && teamA != null
                ? teamA.getTeamName()
                : extractNote(notes, "homeName", match.getPlaceholderTeamA() != null ? match.getPlaceholderTeamA() : "");
        String away = updatedB && teamB != null
                ? teamB.getTeamName()
                : extractNote(notes, "awayName", match.getPlaceholderTeamB() != null ? match.getPlaceholderTeamB() : "");
        String homeFlat = updatedA ? "" : extractNote(notes, "homeFlat", "");
        String awayFlat = updatedB ? "" : extractNote(notes, "awayFlat", "");
        String group = extractNote(notes, "groupName", "");
        match.setMatchNotes(String.format(
                "{\"homeName\":\"%s\",\"homeFlat\":\"%s\",\"awayName\":\"%s\",\"awayFlat\":\"%s\",\"groupName\":\"%s\"}",
                home.replace("\"", "'"), homeFlat.replace("\"", "'"),
                away.replace("\"", "'"), awayFlat.replace("\"", "'"),
                group.replace("\"", "'")));
    }

    @Transactional
    public SportsMatchResponse adminFixKnockoutMatch(Long matchId, SportsMatchAdminFixRequest request) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
        if (match.getGroup() != null || match.getRound() == MatchRound.GROUP_STAGE
                || match.getRound() == MatchRound.LEAGUE_MATCH || match.getRound() == MatchRound.SWISS_ROUND) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "Bracket fixes are only available for knockout matches");
        }
        Long configId = match.getConfig().getId();

        // 1) Re-link the next round
        if (request.nextMatchId() != null) {
            SportsTournamentMatch next = matchRepo.findById(request.nextMatchId())
                    .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", request.nextMatchId()));
            if (!next.getConfig().getId().equals(configId) || next.getId().equals(matchId)) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "Next match must be another match in the same tournament");
            }
            String slot = request.nextSlot() == null ? "" : request.nextSlot().trim().toUpperCase();
            if (!slot.equals("A") && !slot.equals("B")) {
                throw new com.manacommunity.api.exception.InvalidInputException("nextSlot must be A or B");
            }
            for (SportsTournamentMatch other : matchRepo.findByConfigId(configId)) {
                boolean changed = false;
                if (matchId.equals(other.getWinnerFeedFromMatchA())) { other.setWinnerFeedFromMatchA(null); changed = true; }
                if (matchId.equals(other.getWinnerFeedFromMatchB())) { other.setWinnerFeedFromMatchB(null); changed = true; }
                if (changed) matchRepo.save(other);
            }
            Long occupant = slot.equals("A") ? next.getWinnerFeedFromMatchA() : next.getWinnerFeedFromMatchB();
            if (occupant != null && !occupant.equals(matchId)) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "That slot of the next match is already fed by another match");
            }
            if (slot.equals("A")) next.setWinnerFeedFromMatchA(matchId); else next.setWinnerFeedFromMatchB(matchId);
            match.setWinnerAdvancesToMatchId(next.getId());
            matchRepo.save(next);
            matchRepo.save(match);
        }

        SportsTournamentMatch nextMatch = match.getWinnerAdvancesToMatchId() == null ? null
                : matchRepo.findById(match.getWinnerAdvancesToMatchId()).orElse(null);
        java.util.Set<MatchStatus> startedOrDone = java.util.EnumSet.of(
                MatchStatus.IN_PROGRESS, MatchStatus.LIVE, MatchStatus.SUSPENDED, MatchStatus.RESUMED,
                MatchStatus.COMPLETED, MatchStatus.ABANDONED, MatchStatus.NO_RESULT, MatchStatus.FORFEITED,
                MatchStatus.WALKOVER);

        // 2) Reset result
        if (Boolean.TRUE.equals(request.resetResult())) {
            if (nextMatch != null && startedOrDone.contains(nextMatch.getStatus())) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "Cannot reset: the next-round match has already started or finished. Reset that match first");
            }
            matchResultRepo.findByMatchId(matchId).ifPresent(matchResultRepo::delete);
            match.setWinner(null);
            match.setWinnerName(null);
            match.setWinnerSide(null);
            match.setScoreTeamA(null);
            match.setScoreTeamB(null);
            match.setResultType(null);
            match.setWinMargin(null);
            match.setStartedAt(null);
            match.setCompletedAt(null);
            match.setStatus(MatchStatus.PUBLISHED);
            if (nextMatch != null) {
                String label = "Match " + match.getMatchNumber() + " (Winner)";
                if (matchId.equals(nextMatch.getWinnerFeedFromMatchA())) {
                    nextMatch.setTeamA(null);
                    nextMatch.setPlaceholderTeamA(label);
                } else if (matchId.equals(nextMatch.getWinnerFeedFromMatchB())) {
                    nextMatch.setTeamB(null);
                    nextMatch.setPlaceholderTeamB(label);
                }
                matchRepo.save(nextMatch);
            }
            matchRepo.save(match);
        }

        // 3) Record winner and advance
        if (request.winnerTeamId() != null) {
            SportsAuctionTeam a = match.getTeamA();
            SportsAuctionTeam b = match.getTeamB();
            SportsAuctionTeam winner;
            String side;
            if (a != null && request.winnerTeamId().equals(a.getId())) { winner = a; side = "A"; }
            else if (b != null && request.winnerTeamId().equals(b.getId())) { winner = b; side = "B"; }
            else {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "Winner must be one of the two participants of this match");
            }
            if (nextMatch != null && startedOrDone.contains(nextMatch.getStatus())
                    && !(winner.equals(side.equals("A") ? nextMatch.getTeamA() : nextMatch.getTeamB()))) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "Cannot change the winner: the next-round match has already started or finished");
            }
            if (nextMatch == null && match.getRound() != MatchRound.FINAL && match.getRound() != MatchRound.SUPER_FINAL
                    && match.getRound() != MatchRound.GRAND_FINAL && match.getRound() != MatchRound.THIRD_PLACE) {
                throw new com.manacommunity.api.exception.InvalidInputException(
                        "This match has no next-round link. Set the next match and slot first");
            }
            Boolean sideA = null;
            if (nextMatch != null) {
                if (matchId.equals(nextMatch.getWinnerFeedFromMatchA())) sideA = true;
                else if (matchId.equals(nextMatch.getWinnerFeedFromMatchB())) sideA = false;
                else throw new com.manacommunity.api.exception.InvalidInputException(
                        "Next match is not linked to this match. Set the next match and slot first");
            }
            match.setWinner(winner);
            match.setWinnerName(winner.getTeamName());
            match.setWinnerSide(side);
            match.setStatus(MatchStatus.COMPLETED);
            if (match.getCompletedAt() == null) match.setCompletedAt(LocalDateTime.now());
            matchRepo.save(match);
            SportsMatchResult result = matchResultRepo.findByMatchId(matchId)
                    .orElseGet(() -> SportsMatchResult.builder().match(match).build());
            result.setResultType(com.manacommunity.api.sports.model.ResultType.WIN);
            matchResultRepo.save(result);
            if (nextMatch != null) {
                if (sideA) {
                    nextMatch.setTeamA(winner);
                    nextMatch.setPlaceholderTeamA(winner.getTeamName());
                } else {
                    nextMatch.setTeamB(winner);
                    nextMatch.setPlaceholderTeamB(winner.getTeamName());
                }
                matchRepo.save(nextMatch);
            }
        }
        return toMatchResponse(matchRepo.findById(matchId).orElse(match));
    }

    @Transactional
    public SportsBatchRescheduleResponse batchReschedule(Long configId, SportsBatchRescheduleRequest req) {
        Long targetConfigId = configId != null ? configId : req.configId();
        List<SportsTournamentMatch> matches;
        if (req.matchIds() != null && !req.matchIds().isEmpty()) {
            matches = matchRepo.findAllById(req.matchIds());
        } else if (targetConfigId != null) {
            matches = matchRepo.findByConfigIdOrderByScheduledAt(targetConfigId);
        } else {
            return new SportsBatchRescheduleResponse(0, "No tournament or matches specified", List.of());
        }

        // Filter: NEVER touch completed, cancelled or bye matches
        LocalDateTime cutoff = null;
        if (req.fromDateTime() != null && !req.fromDateTime().isBlank()) {
            try {
                cutoff = parseDateTime(req.fromDateTime());
            } catch (Exception e) {
                log.warn("Failed to parse fromDateTime '{}': {}", req.fromDateTime(), e.getMessage());
            }
        }
        final LocalDateTime finalCutoff = cutoff;

        List<SportsTournamentMatch> eligible = matches.stream()
                .filter(m -> m.getStatus() != MatchStatus.COMPLETED && m.getStatus() != MatchStatus.CANCELLED)
                .filter(m -> m.getStatus() != MatchStatus.BYE && m.getStatus() != MatchStatus.AUTO_ADVANCED)
                .filter(m -> finalCutoff == null || (m.getScheduledAt() != null && !m.getScheduledAt().isBefore(finalCutoff)))
                .sorted(java.util.Comparator.comparing(SportsTournamentMatch::getScheduledAt, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                        .thenComparing(m -> Objects.requireNonNullElse(m.getMatchNumber(), 0)))
                .toList();

        if (eligible.isEmpty()) {
            return new SportsBatchRescheduleResponse(0, "No eligible uncompleted matches found to reschedule", List.of());
        }

        String mode = req.mode() != null ? req.mode().trim().toUpperCase() : "TIME_SHIFT";

        if ("TIME_SHIFT".equals(mode)) {
            int delayMinutes = req.delayMinutes() != null ? req.delayMinutes() : 0;
            for (SportsTournamentMatch m : eligible) {
                if (m.getScheduledAt() != null) {
                    m.setScheduledAt(m.getScheduledAt().plusMinutes(delayMinutes));
                }
            }
        } else if ("NEW_DATE".equals(mode)) {
            if (req.newDate() == null || req.newDate().isBlank()) {
                throw new IllegalArgumentException("newDate must be provided for NEW_DATE mode");
            }
            java.time.LocalDate targetDate = java.time.LocalDate.parse(req.newDate().trim());
            java.time.LocalTime targetStartTime = parseLocalTime(req.startTime());

            if (req.intervalMinutes() != null && req.intervalMinutes() > 0) {
                // Group by Court (or null for unassigned) to prevent court double-booking
                Map<Long, List<SportsTournamentMatch>> byCourt = new java.util.LinkedHashMap<>();
                for (SportsTournamentMatch m : eligible) {
                    Long cId = m.getCourt() != null ? m.getCourt().getId() : -1L;
                    byCourt.computeIfAbsent(cId, k -> new java.util.ArrayList<>()).add(m);
                }
                for (List<SportsTournamentMatch> courtMatches : byCourt.values()) {
                    for (int i = 0; i < courtMatches.size(); i++) {
                        LocalDateTime newDt = LocalDateTime.of(targetDate, targetStartTime).plusMinutes((long) i * req.intervalMinutes());
                        courtMatches.get(i).setScheduledAt(newDt);
                    }
                }
            } else {
                // Preserve relative offsets between matches from the first match
                LocalDateTime baseOriginal = eligible.stream()
                        .map(SportsTournamentMatch::getScheduledAt)
                        .filter(Objects::nonNull)
                        .min(java.util.Comparator.naturalOrder())
                        .orElse(LocalDateTime.now());

                LocalDateTime targetBase = LocalDateTime.of(targetDate, targetStartTime);
                for (SportsTournamentMatch m : eligible) {
                    if (m.getScheduledAt() != null) {
                        long diff = java.time.Duration.between(baseOriginal, m.getScheduledAt()).toMinutes();
                        m.setScheduledAt(targetBase.plusMinutes(Math.max(0, diff)));
                    } else {
                        m.setScheduledAt(targetBase);
                    }
                }
            }
        }

        // Validate conflicts across resulting config schedule before saving
        Long auditConfigId = targetConfigId != null ? targetConfigId
                : (eligible.get(0).getConfig() != null ? eligible.get(0).getConfig().getId() : null);
        if (stageService != null && auditConfigId != null) {
            List<SportsTournamentMatch> allConfigMatches = matchRepo.findByConfigId(auditConfigId);
            Map<Long, SportsTournamentMatch> updatedById = eligible.stream()
                    .collect(Collectors.toMap(SportsTournamentMatch::getId, m -> m, (a, b) -> a));
            List<SportsTournamentMatch> effectiveMatches = allConfigMatches.stream()
                    .map(m -> updatedById.getOrDefault(m.getId(), m))
                    .toList();
            for (SportsTournamentMatch m : eligible) {
                if (m.getScheduledAt() == null) continue;
                Long cId = m.getCourt() != null ? m.getCourt().getId() : null;
                List<TournamentStageService.ImpactResult.Conflict> conflicts =
                        stageService.detectMatchConflicts(m, m.getScheduledAt(), cId, effectiveMatches, null);
                List<String> critical = conflicts.stream()
                        .filter(c -> "CRITICAL".equalsIgnoreCase(c.severity()))
                        .map(TournamentStageService.ImpactResult.Conflict::description)
                        .toList();
                if (!critical.isEmpty()) {
                    throw new com.manacommunity.api.exception.InvalidInputException(
                            "Batch reschedule blocked by schedule conflicts on Match #" + m.getMatchNumber()
                                    + ": " + String.join("; ", critical));
                }
            }
        }

        if (versionRepo != null && auditConfigId != null) {
            SportsTournamentConfig configRef = eligible.get(0).getConfig();
            if (configRef != null) {
                int nextVersion = versionRepo.findMaxVersionNumber(auditConfigId) + 1;
                List<Long> changedIds = eligible.stream().map(SportsTournamentMatch::getId).toList();
                SportsScheduleVersion version = SportsScheduleVersion.builder()
                        .config(configRef)
                        .versionNumber(nextVersion)
                        .changeReason("Batch reschedule (" + mode + ") of " + eligible.size() + " matches")
                        .changedMatchIdsJson(changedIds.toString())
                        .publishedBy("scheduler")
                        .status(SportsScheduleVersion.VersionStatus.PUBLISHED)
                        .build();
                versionRepo.save(version);
                eligible.forEach(m -> m.setScheduleVersionId(version.getId()));
            }
        }

        List<SportsTournamentMatch> saved = matchRepo.saveAll(eligible);
        log.info("Batch rescheduled {} matches for configId={} in mode={}", saved.size(), targetConfigId, mode);
        return new SportsBatchRescheduleResponse(
                saved.size(),
                "Successfully rescheduled " + saved.size() + " matches",
                saved.stream().map(this::toMatchResponse).toList()
        );
    }

    private LocalDateTime parseDateTime(String dtStr) {
        if (dtStr == null || dtStr.isBlank()) return null;
        if (dtStr.endsWith("Z")) {
            return java.time.Instant.parse(dtStr).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime();
        } else if (dtStr.contains("+") || (dtStr.lastIndexOf('-') > 10)) {
            return java.time.OffsetDateTime.parse(dtStr).toLocalDateTime();
        }
        return LocalDateTime.parse(dtStr);
    }

    private java.time.LocalTime parseLocalTime(String timeStr) {
        if (timeStr == null || timeStr.isBlank()) {
            return java.time.LocalTime.of(9, 0);
        }
        String t = timeStr.trim().toUpperCase();
        var m12 = java.util.regex.Pattern.compile("^(\\d{1,2}):(\\d{2})\\s*(AM|PM)?$").matcher(t);
        if (m12.find()) {
            int h = Integer.parseInt(m12.group(1));
            int m = Integer.parseInt(m12.group(2));
            String meridiem = m12.group(3);
            if ("PM".equalsIgnoreCase(meridiem) && h < 12) h += 12;
            if ("AM".equalsIgnoreCase(meridiem) && h == 12) h = 0;
            return java.time.LocalTime.of(h, m);
        }
        var m24 = java.util.regex.Pattern.compile("^(\\d{1,2}):(\\d{2})$").matcher(t);
        if (m24.find()) {
            return java.time.LocalTime.of(Integer.parseInt(m24.group(1)), Integer.parseInt(m24.group(2)));
        }
        return java.time.LocalTime.of(9, 0);
    }

    public List<SportsMatchResponse> getUpcomingMatchesForTeam(Long teamId) {
        // Placeholder — returns empty list (no custom query yet).
        return List.of();
    }

    // ═══════════════════════════════════════════════════════════════
    // BRACKET advance / seeding / swiss (delegate to SportsBracketGenerator)
    // ═══════════════════════════════════════════════════════════════
    @Transactional
    public SportsTournamentScheduleResponse advanceBracket(SportsMatchResultRequest req) {
        SportsTournamentConfig config = bracketGenerator.applyResult(req);
        if (req.tossWinnerTeamId() != null || req.tossDecision() != null) {
            SportsTournamentMatch match = matchRepo.findById(req.matchId())
                    .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", req.matchId()));
            SportsAuctionTeam tossWinner = null;
            if (req.tossWinnerTeamId() != null) {
                tossWinner = teamRepo.findById(req.tossWinnerTeamId())
                        .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", req.tossWinnerTeamId()));
                match.setTossWinner(tossWinner);
            }
            if (req.tossDecision() != null) {
                match.setTossDecision(req.tossDecision());
            }
            matchRepo.save(match);

            SportsMatchResult matchResult = matchResultRepo.findByMatchId(match.getId())
                    .orElseGet(() -> SportsMatchResult.builder().match(match).build());
            if (tossWinner != null) {
                matchResult.setTossWinner(tossWinner);
            }
            if (req.tossDecision() != null) {
                matchResult.setTossDecision(req.tossDecision());
            }
            matchResultRepo.save(matchResult);
        }
        // Winner notification (every result) + tournament-completion email (on the FINAL).
        resultNotifier.notifyMatchResult(req.matchId());
        return buildResponse(config);
    }

    public void seedKnockoutFromGroups(Long configId) {
        bracketGenerator.seedKnockoutFromGroups(configId);
    }

    public List<SportsTournamentMatch> generateNextSwissRound(Long configId) {
        return bracketGenerator.generateNextSwissRound(configId);
    }

    // ═══════════════════════════════════════════════════════════════
    // CONFIG CRUD / MANUAL / PERSISTENCE (delegate to SportsMatchPersistenceService)
    // ═══════════════════════════════════════════════════════════════
    public SportsTournamentConfig saveTournamentConfig(SportsTournamentConfigRequest req, Long adminUserId) {
        return matchPersistence.saveTournamentConfig(req, adminUserId);
    }

    public SportsTournamentConfig updateTournamentConfig(Long configId, SportsTournamentConfigRequest req) {
        return matchPersistence.updateTournamentConfig(configId, req);
    }

    public SportsTournamentConfigResponse toConfigResponse(SportsTournamentConfig c) {
        return matchPersistence.toConfigResponse(c);
    }

    public List<SportsTournamentConfigResponse> getConfigsByCommunity(Long communityId) {
        return matchPersistence.getConfigsByCommunity(communityId);
    }

    public void deleteTournamentConfig(Long configId) {
        matchPersistence.deleteTournamentConfig(configId);
    }

    @Transactional
    public SportsTournamentConfigResponse publishTournamentConfig(Long configId) {
        SportsTournamentConfig config = configRepo.findById(configId)
            .or(() -> configRepo.findByEventId(configId).stream().findFirst())
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentConfig", configId));

        config.setStatus(SportsTournamentConfig.TournamentStatus.ACTIVE);
        SportsTournamentConfig saved = configRepo.save(config);

        matchRepo.updateStatusByConfigId(saved.getId(), MatchStatus.PUBLISHED);

        try {
            notificationService.notifySchedulePublished(saved.getId());
        } catch (Exception ex) {
            log.error("Failed to send schedule published notifications for config id={}: {}", saved.getId(), ex.getMessage(), ex);
        }

        log.info("Published tournament config id={} name={}", saved.getId(), saved.getTournamentName());
        return toConfigResponse(saved);
    }

    public void assignTeamsToGroups(Long configId, List<GroupAssignmentRequest> assignments) {
        matchPersistence.assignTeamsToGroups(configId, assignments);
    }

    public SportsTournamentMatch scheduleManualMatch(Long configId, SportsMatchScheduleRequest req) {
        return matchPersistence.scheduleManualMatch(configId, req);
    }

    public void deleteMatch(Long matchId) {
        matchPersistence.deleteMatch(matchId);
    }

    /**
     * Unified deferred save. Persistence runs in its own transaction; on PUBLISHED
     * we notify participants AFTER it commits so a rollback never sends notifications.
     */
    public SportsScheduleSaveResponse saveSchedule(SportsScheduleSaveRequest req, Long adminUserId) {
        SportsScheduleSaveResponse resp = matchPersistence.saveSchedule(req, adminUserId);
        if (isPublished(req.status()) && resp.config() != null) {
            try {
                notificationService.notifySchedulePublished(resp.config().id());
            } catch (Exception ex) {
                log.error("Failed to send schedule published notifications for config id={}: {}", resp.config().id(), ex.getMessage(), ex);
            }
        }
        return resp;
    }

    public int saveMatchesBulk(Long configId, List<SportsBulkMatchSaveRequest.MatchData> matches) {
        return matchPersistence.saveMatchesBulk(configId, matches);
    }

    public int updateMatchesStatus(Long configId, String statusStr) {
        int updated = matchPersistence.updateMatchesStatus(configId, statusStr);
        if (isPublished(statusStr)) {
            try {
                notificationService.notifySchedulePublished(configId);
            } catch (Exception ex) {
                log.error("Failed to send schedule published notifications for config id={}: {}", configId, ex.getMessage(), ex);
            }
        }
        return updated;
    }

    public int deleteMatchesByConfigId(Long configId) {
        return matchPersistence.deleteMatchesByConfigId(configId);
    }

    private boolean isPublished(String status) {
        return status != null && "PUBLISHED".equalsIgnoreCase(status.trim());
    }

    // ═══════════════════════════════════════════════════════════════
    // RESPONSE MAPPING (reads)
    // ═══════════════════════════════════════════════════════════════
    private SportsTournamentScheduleResponse buildResponse(SportsTournamentConfig config) {
        List<SportsTournamentMatch> matches = matchRepo.findByConfigIdOrderByScheduledAt(config.getId());
        List<SportsTournamentGroup> groups  = groupRepo.findByConfigIdOrderByGroupOrder(config.getId());

        int totalRounds = matches.stream()
            .mapToInt(m -> Objects.requireNonNullElse(m.getRoundNumber(), 1))
            .max().orElse(0);

        // Build group responses
        List<SportsTournamentGroupResponse> groupResponses = groups.stream().map(g -> {
            List<StandingResponse> standings = standingRepo
                .findByGroupIdOrderByPointsDescNetRunRateDesc(g.getId())
                .stream().map(this::toStandingResponse)
                .collect(Collectors.toList());
            List<SportsMatchResponse> gMatches = matches.stream()
                .filter(m -> g.equals(m.getGroup()))
                .map(this::toMatchResponse).toList();
            return new SportsTournamentGroupResponse(g.getId(), g.getGroupName(), standings, gMatches);
        }).toList();

        // Build round responses (null-safe roundNumber grouping and sorting)
        Map<Integer, List<SportsTournamentMatch>> byRound = matches.stream()
            .collect(Collectors.groupingBy(m -> Objects.requireNonNullElse(m.getRoundNumber(), 1)));
        List<RoundResponse> rounds = byRound.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .map(e -> new RoundResponse(
                (e.getValue().get(0).getRound() != null ? e.getValue().get(0).getRound().name() : "ROUND " + e.getKey()),
                e.getKey(),
                e.getValue().stream().map(this::toMatchResponse).toList()))
            .toList();

        return new SportsTournamentScheduleResponse(
            config.getId(), config.getTournamentName(), config.getTournamentType().name(),
            config.getTotalTeams(), matches.size(), totalRounds,
            config.getStartDate(), config.getEndDate(),
            groupResponses, rounds,
            matches.stream().map(this::toMatchResponse).toList()
        );
    }

    public SportsMatchResponse toMatchResponse(SportsTournamentMatch m) {
        String teamAName = m.getTeamA() != null ? m.getTeamA().getTeamName() : (m.getPlaceholderTeamA() != null && !m.getPlaceholderTeamA().isBlank() ? m.getPlaceholderTeamA() : extractNote(m.getMatchNotes(), "homeName", "TBD"));
        String teamBName = m.getTeamB() != null ? m.getTeamB().getTeamName() : (m.getPlaceholderTeamB() != null && !m.getPlaceholderTeamB().isBlank() ? m.getPlaceholderTeamB() : extractNote(m.getMatchNotes(), "awayName", "TBD"));

        teamAName = resolveTeamName(teamAName, m.getWinnerFeedFromMatchA());
        teamBName = resolveTeamName(teamBName, m.getWinnerFeedFromMatchB());

        String roundName = m.getRound() != null ? m.getRound().name() : extractNote(m.getMatchNotes(), "groupName", "TBD");
        String teamAFlat = extractNote(m.getMatchNotes(), "homeFlat", null);
        String teamBFlat = extractNote(m.getMatchNotes(), "awayFlat", null);

        return new SportsMatchResponse(
            m.getId(), roundName,
            Objects.requireNonNullElse(m.getMatchNumber(), 0),
            Objects.requireNonNullElse(m.getBracketSlot(), 0),
            m.getTeamA() != null ? m.getTeamA().getId() : null,
            teamAName,
            m.getTeamB() != null ? m.getTeamB().getId() : null,
            teamBName,
            m.getTeamA() != null ? m.getTeamA().getColorHex() : "#555",
            m.getTeamB() != null ? m.getTeamB().getColorHex() : "#555",
            m.getScheduledAt() != null ? m.getScheduledAt().toString() : "",
            m.getVenue() != null ? m.getVenue().getId() : null,
            m.getVenue() != null ? m.getVenue().getName() : null,
            m.getCourt() != null ? m.getCourt().getId() : null,
            m.getCourt() != null ? m.getCourt().getName() : null,
            m.getStatus() != null ? m.getStatus().name() : "SCHEDULED",
            m.getScoreTeamA(), m.getScoreTeamB(),
            m.getWinner() != null ? m.getWinner().getTeamName() : (m.getWinnerName() != null ? m.getWinnerName() : null),
            m.getWinnerAdvancesToMatchId(),
            m.getStatus() == MatchStatus.BYE || m.getStatus() == MatchStatus.AUTO_ADVANCED,
            teamAFlat,
            teamBFlat,
            m.getPlaceholderTeamA(),
            m.getPlaceholderTeamB(),
            m.getTeamA() != null ? m.getTeamA().getLogoUrl() : null,
            m.getTeamB() != null ? m.getTeamB().getLogoUrl() : null
        );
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
        } catch (Exception e) {
            log.debug("Could not extract {} from matchNotes: {}", key, e.getMessage());
        }
        return fallback;
    }

    private String resolveTeamName(String currentName, Long feederMatchId) {
        if (isPlaceholder(currentName) && feederMatchId != null) {
            try {
                SportsTournamentMatch feeder = matchRepo.findById(feederMatchId).orElse(null);
                if (feeder != null && feeder.getStatus() == MatchStatus.COMPLETED) {
                    String win = feeder.getWinner() != null ? feeder.getWinner().getTeamName() : feeder.getWinnerName();
                    if (win != null && !win.isBlank() && !isPlaceholder(win)) {
                        return win;
                    }
                }
            } catch (Exception ignored) {}
        }
        return currentName;
    }

    private boolean isPlaceholder(String name) {
        if (name == null || name.isBlank()) return true;
        String trimmed = name.trim();
        if ("TBD".equalsIgnoreCase(trimmed) || "TBA".equalsIgnoreCase(trimmed) || "dummy".equalsIgnoreCase(trimmed) || "—".equals(trimmed)) return true;
        String upper = trimmed.toUpperCase();
        if (upper.contains("(WINNER)") || upper.startsWith("WINNER OF") || upper.startsWith("LOSER OF")) return true;
        return false;
    }


    private StandingResponse toStandingResponse(SportsGroupTeamStanding s) {
        return new StandingResponse(
            0,
            s.getTeam() != null ? s.getTeam().getId() : 0L,
            s.getTeam() != null ? s.getTeam().getTeamName() : "TBD",
            s.getTeam() != null ? s.getTeam().getColorHex() : "#555",
            s.getPlayed(), s.getWon(), s.getLost(), s.getDrawn(), s.getPoints(),
            Objects.requireNonNullElse(s.getNetRunRate(), 0.0), s.getQualified()
        );
    }
}
