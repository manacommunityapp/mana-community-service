package com.manacommunity.api.sports.scheduler;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.sports.dto.GroupAssignmentRequest;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsCourt;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.model.TournamentType;
import com.manacommunity.api.sports.model.SportsVenue;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsCourtRepository;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;
import com.manacommunity.api.sports.repository.SportsVenueRepository;


import com.manacommunity.api.model.Community;

import com.manacommunity.api.user.repository.AppUserRepository;

import com.manacommunity.api.user.model.AppUser;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.util.HtmlSanitizer;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Owns all persistence for the scheduler: tournament-config CRUD, the unified
 * transactional schedule save, bulk match writes, status updates, deletes, and
 * manual (drag-and-drop) scheduling. Building a match entity from a UI payload
 * lives here too.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SportsMatchPersistenceService {

    private final SportsTournamentConfigRepository  configRepo;
    private final SportsTournamentGroupRepository   groupRepo;
    private final SportsTournamentMatchRepository   matchRepo;
    private final SportsGroupTeamStandingRepository standingRepo;
    private final SportsAuctionTeamRepository       teamRepo;
    private final AppUserRepository           userRepo;
    private final SportsMetaRepository         sportMetaRepo;
    private final CommunityRepository         communityRepo;
    private final SportsEventRepository       eventRepo;
    private final SportsVenueRepository             venueRepo;
    private final SportsCourtRepository             courtRepo;
    private final SportsTimeSlotAllocator           timeSlots;
    private final SportsScoringConfigRepository     scoringConfigRepo;
    private final SportsMatchResultRepository       matchResultRepo;
    private final SportsTournamentStageRepository   stageRepo;
    // All non-cascading FK children of SportsTournamentMatch / SportsTournamentConfig
    private final SportsBattingPerformanceRepository   battingPerfRepo;
    private final SportsBowlingPerformanceRepository   bowlingPerfRepo;
    private final SportsMatchInningsRepository         matchInningsRepo;
    private final SportsMatchBallEventRepository       ballEventRepo;
    private final SportsMatchEventRepository           matchEventRepo;
    private final SportsMatchOfficialRepository        matchOfficialRepo;
    private final SportsMatchPeriodScoreRepository     periodScoreRepo;
    private final SportsMatchPostponementRepository    postponementRepo;
    private final SportsPlayerMatchStatsRepository     playerMatchStatsRepo;
    private final SportsScoringCorrectionRepository    scoringCorrectionRepo;
    private final SportsRaceResultRepository           raceResultRepo;
    private final SportsScoringCommandRepository       scoringCommandRepo;
    private final SportsMatchStreamRepository          matchStreamRepo;
    private final SportsScheduleVersionRepository      scheduleVersionRepo;
    private final SportsTournamentReserveDayRepository reserveDayRepo;
    private final SportsPlayerTournamentStatsRepository playerTournamentStatsRepo;
    private final AuditService                      auditService;
    private final ObjectMapper                      objectMapper;
    private final com.manacommunity.api.sports.service.SportsEventPhaseService phaseService;

    // ═══════════════════════════════════════════════════════════════
    // CONFIG CRUD
    // ═══════════════════════════════════════════════════════════════
    @Transactional
    public void deleteTournamentConfig(Long configId) {
        SportsTournamentConfig config = configRepo.findById(configId)
            .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentConfig", configId));

        if (config.getStatus() != SportsTournamentConfig.TournamentStatus.DRAFT) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST,
                "Only tournament configurations in DRAFT status can be deleted. Current status: " + config.getStatus());
        }

        // 1. Cricket innings chain: batting/bowling perf → innings → match_result → match
        battingPerfRepo.deleteByConfigId(configId);
        bowlingPerfRepo.deleteByConfigId(configId);
        matchInningsRepo.deleteByConfigId(configId);

        // 2. Direct match children (FK → match, no cascade)
        ballEventRepo.deleteByConfigId(configId);
        matchEventRepo.deleteByConfigId(configId);
        matchOfficialRepo.deleteByConfigId(configId);
        periodScoreRepo.deleteByConfigId(configId);
        postponementRepo.deleteByConfigId(configId);
        playerMatchStatsRepo.deleteByConfigId(configId);
        scoringCorrectionRepo.deleteByConfigId(configId);
        raceResultRepo.deleteByConfigId(configId);
        scoringCommandRepo.deleteByConfigId(configId);

        // 3. Match streams — entity-level delete so cameras/messages cascade (CascadeType.ALL)
        List<Long> matchIds = matchRepo.findByConfigId(configId).stream()
            .map(SportsTournamentMatch::getId).toList();
        if (!matchIds.isEmpty()) {
            matchStreamRepo.deleteAll(matchStreamRepo.findAllByMatchIdIn(matchIds));
        }

        // 4. Scoring config (FK → config)
        scoringConfigRepo.deleteByTournamentConfigId(configId);

        // 5. Match results (FK → match, no cascade)
        matchResultRepo.deleteAll(matchResultRepo.findByMatch_Config_Id(configId));

        // 6. Bulk delete matches — nullify self-referential bracket links first to avoid
        //    any db-level FK on those columns, then bulk delete
        matchRepo.nullifyBracketLinksForConfig(configId);
        matchRepo.deleteByConfigId(configId);

        // 7. Config-level children (FK → config, must precede stage and config deletion)
        scheduleVersionRepo.deleteByConfigId(configId);
        reserveDayRepo.deleteByConfigId(configId);
        playerTournamentStatsRepo.deleteByConfigId(configId);

        // 8. Stages (FK → config, no cascade)
        stageRepo.deleteAll(stageRepo.findByConfigIdOrderByStageOrder(configId));

        // 9. Group standings → groups (FK → config)
        List<SportsTournamentGroup> groups = groupRepo.findByConfigIdOrderByGroupOrder(configId);
        for (SportsTournamentGroup group : groups) {
            standingRepo.deleteAll(standingRepo.findByGroupIdOrderByPointsDescNetRunRateDesc(group.getId()));
        }
        groupRepo.deleteAll(groups);

        configRepo.delete(config);

        auditService.record(
            AuditAction.TOURNAMENT_SCHEDULE_SAVED,
            AuditModule.TOURNAMENT,
            "SportsTournamentConfig",
            String.valueOf(configId),
            null,
            "Deleted draft tournament config: " + config.getTournamentName()
        );
        log.info("Deleted draft tournament config id={} name={}", configId, config.getTournamentName());
    }
    @Transactional
    public SportsTournamentConfig saveTournamentConfig(SportsTournamentConfigRequest req, Long adminUserId) {
        SportsTournamentConfig config = buildConfig(req, adminUserId);
        config = configRepo.save(config);
        log.info("SportsTournament config saved (DRAFT): [{}] type={}", config.getTournamentName(), config.getTournamentType());
        return config;
    }

    @Transactional
    public SportsTournamentConfig updateTournamentConfig(Long configId, SportsTournamentConfigRequest req) {
        SportsTournamentConfig config = configRepo.findById(configId).orElseThrow(
            () -> new IllegalArgumentException("SportsTournament config not found: " + configId));

        config.setTournamentName(HtmlSanitizer.sanitizePlainText(req.tournamentName()));
        config.setSport(sportMetaRepo.findById(req.sportId()).orElseThrow(() -> new ResourceNotFoundException("Sport", req.sportId())));
        config.setCommunity(communityRepo.findById(req.communityId()).orElseThrow(() -> new ResourceNotFoundException("Community", req.communityId())));
        if (req.eventId() != null) config.setEvent(eventRepo.findById(req.eventId()).orElseThrow(() -> new ResourceNotFoundException("SportsEvent", req.eventId())));
        config.setTournamentType(TournamentType.valueOf(req.tournamentType()));
        config.setTotalTeams(req.totalTeams());
        config.setNumberOfGroups(req.numberOfGroups());
        config.setTeamsAdvancingPerGroup(req.teamsAdvancingPerGroup());
        config.setSwissRounds(req.swissRounds());
        config.setThirdPlaceMatch(Objects.requireNonNullElse(req.thirdPlaceMatch(), config.getThirdPlaceMatch()));
        config.setHasSeeding(Objects.requireNonNullElse(req.hasSeeding(), config.getHasSeeding()));
        config.setStartDate(req.startDate());
        config.setEndDate(req.endDate());
        config.setMatchDurationMinutes(Objects.requireNonNullElse(req.matchDurationMinutes(), 90));
        config.setBreakBetweenMatchesMinutes(Objects.requireNonNullElse(req.breakBetweenMatchesMinutes(), 30));
        if (req.venueId() != null) config.setVenue(venueRepo.findById(req.venueId()).orElseThrow(() -> new ResourceNotFoundException("Venue", req.venueId())));
        else config.setVenue(null);
        config.setPointsForWin(Objects.requireNonNullElse(req.pointsForWin(), 2));
        config.setPointsForDraw(Objects.requireNonNullElse(req.pointsForDraw(), 1));
        config.setPointsForLoss(Objects.requireNonNullElse(req.pointsForLoss(), 0));

        // Advanced Scheduling & Bracket Settings
        if (req.seedingOrder() != null) config.setSeedingOrder(req.seedingOrder());
        if (req.byesFirstRoundOnly() != null) config.setByesFirstRoundOnly(req.byesFirstRoundOnly());
        if (req.showByesInBracket() != null) config.setShowByesInBracket(req.showByesInBracket());
        if (req.limitMatchesPerDay() != null) config.setLimitMatchesPerDay(req.limitMatchesPerDay());
        if (req.maxMatchesPerDay() != null) config.setMaxMatchesPerDay(req.maxMatchesPerDay());
        if (req.usePlayoffDays() != null) config.setUsePlayoffDays(req.usePlayoffDays());
        if (req.playoffDays() != null) {
            config.setPlayoffDays(req.playoffDays().stream().map(String::valueOf).collect(Collectors.joining(",")));
        }
        if (req.venueAssignType() != null) config.setVenueAssignType(req.venueAssignType());
        if (req.playoffRoundDates() != null || req.playoffRoundTimes() != null ||
            req.playoffRoundDurations() != null || req.playoffRoundModes() != null) {
            config.setPlayoffRoundTimingsJson(serializePlayoffRoundTimings(req));
        }

        config = configRepo.save(config);
        log.info("SportsTournament config updated: [{}]", config.getTournamentName());
        return config;
    }

    public SportsTournamentConfigResponse toConfigResponse(SportsTournamentConfig c) {
        com.manacommunity.api.sports.service.SportsEventPhaseService.MatchBreakdown bd = null;
        try {
            if (c.getId() != null) {
                bd = phaseService.summarizeByConfigIds(List.of(c.getId())).get(c.getId());
            }
        } catch (Exception e) {
            log.debug("Could not summarize matches for config {}: {}", c.getId(), e.getMessage());
        }
        return toConfigResponse(c, bd);
    }

    private SportsTournamentConfigResponse toConfigResponse(
            SportsTournamentConfig c,
            com.manacommunity.api.sports.service.SportsEventPhaseService.MatchBreakdown bd
    ) {
        com.manacommunity.api.sports.service.SportsEventPhaseService.MatchBreakdown effectiveBd =
                bd != null ? bd : com.manacommunity.api.sports.service.SportsEventPhaseService.MatchBreakdown.EMPTY;
        int matchCount = (int) effectiveBd.totalMatches();

        Long sportId = null;
        String sportName = null;
        if (c.getSport() != null) {
            try {
                sportId = c.getSport().getId();
                sportName = c.getSport().getName();
            } catch (Exception e) {
                log.debug("Lazy load sport for config {}: {}", c.getId(), e.getMessage());
                try {
                    if (c.getSport() instanceof org.hibernate.proxy.HibernateProxy hp) {
                        Object idObj = hp.getHibernateLazyInitializer().getIdentifier();
                        if (idObj instanceof Number num) sportId = num.longValue();
                    }
                } catch (Exception ignored) {}
            }
        }

        Long communityId = null;
        String communityName = null;
        if (c.getCommunity() != null) {
            try {
                communityId = c.getCommunity().getId();
                communityName = c.getCommunity().getName();
            } catch (Exception e) {
                log.debug("Lazy load community for config {}: {}", c.getId(), e.getMessage());
                try {
                    if (c.getCommunity() instanceof org.hibernate.proxy.HibernateProxy hp) {
                        Object idObj = hp.getHibernateLazyInitializer().getIdentifier();
                        if (idObj instanceof Number num) communityId = num.longValue();
                    }
                } catch (Exception ignored) {}
            }
        }

        Long eventId = null;
        String eventName = null;
        Long tournamentId = null;
        Boolean showInFeed = null;
        if (c.getEvent() != null) {
            try {
                eventId = c.getEvent().getId();
                eventName = c.getEvent().getName();
                showInFeed = c.getEvent().getShowInFeed();
                try {
                    if (c.getEvent().getTournament() != null) {
                        tournamentId = c.getEvent().getTournament().getId();
                        if (showInFeed == null) {
                            showInFeed = c.getEvent().getTournament().getShowInFeed();
                        }
                    }
                } catch (Exception te) {
                    log.debug("Could not read tournament for event in config {}: {}", c.getId(), te.getMessage());
                }
            } catch (Exception e) {
                log.warn("Lazy load failed on event for config {}, resolving via eventRepo: {}", c.getId(), e.getMessage());
                try {
                    Long rawEventId = null;
                    if (c.getEvent() instanceof org.hibernate.proxy.HibernateProxy hp) {
                        Object idObj = hp.getHibernateLazyInitializer().getIdentifier();
                        if (idObj instanceof Number num) rawEventId = num.longValue();
                    }
                    if (rawEventId != null) {
                        eventId = rawEventId;
                        SportsEvent dbEvent = eventRepo.findById(rawEventId).orElse(null);
                        if (dbEvent != null) {
                            eventName = dbEvent.getName();
                            showInFeed = dbEvent.getShowInFeed();
                            if (dbEvent.getTournament() != null) {
                                tournamentId = dbEvent.getTournament().getId();
                                if (showInFeed == null) {
                                    showInFeed = dbEvent.getTournament().getShowInFeed();
                                }
                            }
                        }
                    }
                } catch (Exception ex) {
                    log.warn("Fallback event lookup also failed for config {}: {}", c.getId(), ex.getMessage());
                }
            }
        }

        Long venueId = null;
        String venueName = null;
        if (c.getVenue() != null) {
            try {
                venueId = c.getVenue().getId();
                venueName = c.getVenue().getName();
            } catch (Exception e) {
                log.debug("Lazy load venue for config {}: {}", c.getId(), e.getMessage());
                try {
                    if (c.getVenue() instanceof org.hibernate.proxy.HibernateProxy hp) {
                        Object idObj = hp.getHibernateLazyInitializer().getIdentifier();
                        if (idObj instanceof Number num) venueId = num.longValue();
                    }
                } catch (Exception ignored) {}
            }
        }

        String tournamentType = c.getTournamentType() != null ? c.getTournamentType().name() : "ROUND_ROBIN";
        String status = c.getStatus() != null ? c.getStatus().name() : "DRAFT";

        List<Integer> parsedPlayoffDays = null;
        if (c.getPlayoffDays() != null && !c.getPlayoffDays().isBlank()) {
            try {
                parsedPlayoffDays = Arrays.stream(c.getPlayoffDays().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(Integer::parseInt)
                    .toList();
            } catch (Exception ignored) {}
        }

        Map<String, String> roundDates = null;
        Map<String, String> roundTimes = null;
        Map<String, String> roundDurations = null;
        Map<String, String> roundModes = null;
        if (c.getPlayoffRoundTimingsJson() != null && !c.getPlayoffRoundTimingsJson().isBlank()) {
            try {
                Map<String, Map<String, String>> parsed = objectMapper.readValue(
                    c.getPlayoffRoundTimingsJson(),
                    new TypeReference<Map<String, Map<String, String>>>() {}
                );
                if (parsed != null) {
                    roundDates = parsed.get("dates");
                    roundTimes = parsed.get("times");
                    roundDurations = parsed.get("durations");
                    roundModes = parsed.get("modes");
                }
            } catch (Exception e) {
                log.warn("Failed to deserialize playoff round timings for config {}: {}", c.getId(), e.getMessage());
            }
        }

        return new SportsTournamentConfigResponse(
            c.getId(), c.getTournamentName(), tournamentType,
            sportId,
            sportName,
            communityId,
            communityName,
            eventId,
            eventName,
            tournamentId,
            c.getTotalTeams(), c.getNumberOfGroups(), c.getTeamsPerGroup(),
            c.getTeamsAdvancingPerGroup(), c.getThirdPlaceMatch(), c.getHasSeeding(),
            c.getSwissRounds(), c.getStartDate(), c.getEndDate(),
            c.getMatchDurationMinutes(), c.getBreakBetweenMatchesMinutes(),
            venueId,
            venueName,
            c.getPointsForWin(), c.getPointsForDraw(),
            c.getPointsForLoss(), status, matchCount,
            c.getCreatedAt(), c.getUpdatedAt(),
            showInFeed,
            c.getSeedingOrder(),
            c.getByesFirstRoundOnly(),
            c.getShowByesInBracket(),
            c.getLimitMatchesPerDay(),
            c.getMaxMatchesPerDay(),
            c.getUsePlayoffDays(),
            parsedPlayoffDays,
            c.getVenueAssignType(),
            roundDates,
            roundTimes,
            roundDurations,
            roundModes,
            (int) effectiveBd.draftMatches(),
            (int) effectiveBd.scheduledMatches(),
            (int) effectiveBd.liveMatches(),
            (int) effectiveBd.completedMatches(),
            effectiveBd.nextMatchAt(),
            phaseService.computeOperationalPhaseFromConfig(c, effectiveBd)
        );
    }

    public List<SportsTournamentConfigResponse> getConfigsByCommunity(Long communityId) {
        List<SportsTournamentConfig> configs = configRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        List<Long> cfgIds = configs.stream().map(SportsTournamentConfig::getId).filter(Objects::nonNull).toList();
        Map<Long, com.manacommunity.api.sports.service.SportsEventPhaseService.MatchBreakdown> byId =
                phaseService.summarizeByConfigIds(cfgIds);
        return configs.stream()
                .map(c -> toConfigResponse(c, byId.get(c.getId())))
                .toList();
    }

    private SportsTournamentConfig buildConfig(SportsTournamentConfigRequest req, Long adminUserId) {
        String playoffDaysStr = (req.playoffDays() != null && !req.playoffDays().isEmpty())
            ? req.playoffDays().stream().map(String::valueOf).collect(Collectors.joining(","))
            : null;

        SportsTournamentConfig.SportsTournamentConfigBuilder builder = SportsTournamentConfig.builder()
            .tournamentName(HtmlSanitizer.sanitizePlainText(req.tournamentName()))
            .sport(sportMetaRepo.findById(req.sportId()).orElseThrow(() -> new ResourceNotFoundException("Sport", req.sportId())))
            .community(communityRepo.findById(req.communityId()).orElseThrow(() -> new ResourceNotFoundException("Community", req.communityId())))
            .tournamentType(TournamentType.valueOf(req.tournamentType()))
            .totalTeams(req.totalTeams())
            .numberOfGroups(req.numberOfGroups())
            .teamsAdvancingPerGroup(req.teamsAdvancingPerGroup())
            .swissRounds(req.swissRounds())
            .thirdPlaceMatch(Objects.requireNonNullElse(req.thirdPlaceMatch(), true))
            .hasSeeding(Objects.requireNonNullElse(req.hasSeeding(), false))
            .startDate(req.startDate())
            .endDate(req.endDate())
            .matchDurationMinutes(Objects.requireNonNullElse(req.matchDurationMinutes(), 90))
            .breakBetweenMatchesMinutes(Objects.requireNonNullElse(req.breakBetweenMatchesMinutes(), 30))
            .venue(req.venueId() != null ? venueRepo.findById(req.venueId()).orElseThrow(() -> new ResourceNotFoundException("Venue", req.venueId())) : null)
            .pointsForWin(Objects.requireNonNullElse(req.pointsForWin(), 2))
            .pointsForDraw(Objects.requireNonNullElse(req.pointsForDraw(), 1))
            .pointsForLoss(Objects.requireNonNullElse(req.pointsForLoss(), 0))
            .seedingOrder(Objects.requireNonNullElse(req.seedingOrder(), "RANDOM"))
            .byesFirstRoundOnly(Objects.requireNonNullElse(req.byesFirstRoundOnly(), true))
            .showByesInBracket(Objects.requireNonNullElse(req.showByesInBracket(), true))
            .limitMatchesPerDay(Objects.requireNonNullElse(req.limitMatchesPerDay(), false))
            .maxMatchesPerDay(Objects.requireNonNullElse(req.maxMatchesPerDay(), 2))
            .usePlayoffDays(Objects.requireNonNullElse(req.usePlayoffDays(), false))
            .playoffDays(playoffDaysStr)
            .venueAssignType(Objects.requireNonNullElse(req.venueAssignType(), "Random"))
            .playoffRoundTimingsJson(serializePlayoffRoundTimings(req))
            .status(SportsTournamentConfig.TournamentStatus.DRAFT)
            .createdBy(userRepo.findById(adminUserId).orElseThrow(() -> new ResourceNotFoundException("AppUser", adminUserId)));

        if (req.eventId() != null) {
            builder.event(eventRepo.findById(req.eventId()).orElseThrow(() -> new ResourceNotFoundException("SportsEvent", req.eventId())));
        }
        return builder.build();
    }

    private String serializePlayoffRoundTimings(SportsTournamentConfigRequest req) {
        if (req == null) return null;
        if (req.playoffRoundDates() == null && req.playoffRoundTimes() == null &&
            req.playoffRoundDurations() == null && req.playoffRoundModes() == null) {
            return null;
        }
        try {
            Map<String, Object> map = new LinkedHashMap<>();
            if (req.playoffRoundDates() != null) map.put("dates", req.playoffRoundDates());
            if (req.playoffRoundTimes() != null) map.put("times", req.playoffRoundTimes());
            if (req.playoffRoundDurations() != null) map.put("durations", req.playoffRoundDurations());
            if (req.playoffRoundModes() != null) map.put("modes", req.playoffRoundModes());
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            log.warn("Failed to serialize playoff round timings: {}", e.getMessage());
            return null;
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // MANUAL SCHEDULING (Drag & Drop UI Integration)
    // ═══════════════════════════════════════════════════════════════
    public SportsTournamentConfig resolveConfig(Long configId) {
        if (configId == null) {
            throw new ResourceNotFoundException("SportsTournamentConfig", "id is null");
        }
        SportsTournamentConfig config = configRepo.findById(configId)
                .or(() -> configRepo.findByEventId(configId).stream().findFirst())
                .orElse(null);

        if (config == null) {
            // Check if configId is an Event ID
            SportsEvent event = eventRepo.findById(configId).orElse(null);
            if (event != null) {
                // Auto-provision a default tournament config for this event so operations can proceed seamlessly
                SportsTournamentConfig newConfig = SportsTournamentConfig.builder()
                    .tournamentName(event.getName() != null ? event.getName() : "Event #" + configId)
                    .sport(event.getSport())
                    .community(event.getCommunity())
                    .event(event)
                    .tournamentType(com.manacommunity.api.sports.model.TournamentType.ROUND_ROBIN)
                    .totalTeams(8)
                    .numberOfGroups(2)
                    .startDate(event.getEventDateStart() != null ? event.getEventDateStart() : java.time.LocalDate.now())
                    .endDate(event.getEventDateEnd() != null ? event.getEventDateEnd() : java.time.LocalDate.now())
                    .status(SportsTournamentConfig.TournamentStatus.DRAFT)
                    .matchDurationMinutes(60)
                    .pointsForWin(2)
                    .pointsForDraw(1)
                    .pointsForLoss(0)
                    .createdAt(LocalDateTime.now())
                    .build();
                return configRepo.save(newConfig);
            }
            throw new ResourceNotFoundException("SportsTournamentConfig", configId);
        }
        return config;
    }

    @Transactional
    public void assignTeamsToGroups(Long configId, List<GroupAssignmentRequest> assignments) {
        SportsTournamentConfig config = resolveConfig(configId);
        Long effectiveConfigId = config.getId();

        // Clear existing group standings for manual mode override
        List<SportsTournamentGroup> groups = groupRepo.findByConfigIdOrderByGroupOrder(effectiveConfigId);
        groups.forEach(g -> standingRepo.deleteAll(standingRepo.findByGroupIdOrderByPointsDescNetRunRateDesc(g.getId())));

        // Group the assignments by groupId
        Map<String, List<GroupAssignmentRequest>> byGroup = assignments.stream()
            .collect(Collectors.groupingBy(GroupAssignmentRequest::groupId));

        int groupOrder = 1;
        for (Map.Entry<String, List<GroupAssignmentRequest>> entry : byGroup.entrySet()) {
            String groupName = entry.getKey();
            if ("UNASSIGNED".equals(groupName)) continue; // don't create a group for unassigned

            // Check if group exists, else create
            SportsTournamentGroup grp = groups.stream()
                .filter(g -> g.getGroupName().equals(groupName))
                .findFirst()
                .orElseGet(() -> {
                    SportsTournamentGroup newGrp = SportsTournamentGroup.builder()
                        .config(config)
                        .groupName(groupName)
                        .groupOrder(0) // update later
                        .build();
                    return groupRepo.save(newGrp);
                });
            grp.setGroupOrder(groupOrder++);
            groupRepo.save(grp);

            for (GroupAssignmentRequest req : entry.getValue()) {
                SportsAuctionTeam team = teamRepo.findById(req.teamId())
                        .orElseThrow(() -> new ResourceNotFoundException("Team", req.teamId()));
                standingRepo.save(SportsGroupTeamStanding.builder()
                    .group(grp)
                    .team(team)
                    .seedRank(0)
                    .build());
            }
        }
    }

    @Transactional
    public SportsTournamentMatch scheduleManualMatch(Long configId, SportsMatchScheduleRequest req) {
        SportsTournamentConfig config = resolveConfig(configId);
        Long effectiveConfigId = config.getId();

        SportsAuctionTeam home = req.homeTeamId() != null ? teamRepo.findById(req.homeTeamId()).orElse(null) : null;
        SportsAuctionTeam away = req.awayTeamId() != null ? teamRepo.findById(req.awayTeamId()).orElse(null) : null;

        // Find group if it's a group stage match
        SportsTournamentGroup group = null;
        if ("GROUP_STAGE".equalsIgnoreCase(req.matchType()) && req.stage() != null) {
            String targetStage = req.stage().replace(" ", "_").toUpperCase();
            group = groupRepo.findByConfigIdOrderByGroupOrder(effectiveConfigId).stream()
                .filter(g -> g.getGroupName().replace(" ", "_").toUpperCase().equals(targetStage))
                .findFirst()
                .orElse(null);
        }

        MatchRound round;
        if ("GROUP_STAGE".equalsIgnoreCase(req.matchType())) {
            round = MatchRound.GROUP_STAGE;
        } else if (req.stage() != null) {
            try {
                round = MatchRound.valueOf(req.stage().trim().toUpperCase());
            } catch (Exception e) {
                log.warn("Could not parse MatchRound for stage '{}', defaulting to QUARTER_FINAL", req.stage());
                round = MatchRound.QUARTER_FINAL;
            }
        } else {
            round = MatchRound.QUARTER_FINAL;
        }

        LocalDateTime scheduledAt = parseDateTimeSafe(req.startTime());
        SportsVenue venue = req.venueId() != null
                ? venueRepo.findById(req.venueId()).orElse(config.getVenue())
                : config.getVenue();
        SportsCourt court = req.courtId() != null
                ? courtRepo.findById(req.courtId()).orElse(null)
                : null;
        int duration = req.durationMinutes() != null && req.durationMinutes() > 0
                ? req.durationMinutes()
                : (config.getMatchDurationMinutes() != null ? config.getMatchDurationMinutes() : 60);

        String homeName = req.homeName();
        if (homeName == null || homeName.isBlank()) {
            homeName = home != null ? home.getTeamName() : "TBD";
        }
        String awayName = req.awayName();
        if (awayName == null || awayName.isBlank()) {
            awayName = away != null ? away.getTeamName() : "TBD";
        }
        String notes = String.format("{\"homeName\":\"%s\",\"homeFlat\":\"%s\",\"awayName\":\"%s\",\"awayFlat\":\"%s\",\"groupName\":\"%s\"}",
            safe(homeName), safe(req.homeFlat()), safe(awayName), safe(req.awayFlat()), safe(req.stage()));

        if (home == null && isRealParticipantName(homeName)) {
            home = resolveOrCreateTeam(config, homeName, "#6366f1");
        }
        if (away == null && isRealParticipantName(awayName)) {
            away = resolveOrCreateTeam(config, awayName, "#f97316");
        }

        SportsTournamentMatch m = SportsTournamentMatch.builder()
            .config(config)
            .community(config.getCommunity())
            .group(group)
            .round(round)
            .teamA(home)
            .teamB(away)
            .scheduledAt(scheduledAt)
            .durationMinutes(duration)
            .venue(venue)
            .court(court)
            .status(MatchStatus.SCHEDULED)
            .matchNotes(notes)
            .build();

        SportsTournamentMatch saved = matchRepo.save(m);

        auditService.record(
            AuditAction.MATCH_SCHEDULED,
            AuditModule.TOURNAMENT,
            "SportsTournamentMatch",
            String.valueOf(saved.getId()),
            null,
            "configId=" + configId + ", round=" + saved.getRound() + ", time=" + saved.getScheduledAt()
        );

        return saved;
    }

    @Transactional
    public void deleteMatch(Long matchId) {
        if (matchId == null) return;
        matchRepo.deleteById(matchId);
        log.info("Deleted tournament match id={}", matchId);
    }

    private LocalDateTime parseDateTimeSafe(String raw) {
        if (raw == null || raw.isBlank()) return LocalDateTime.now();
        String cleaned = raw.trim();
        if (cleaned.endsWith("Z")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        if (cleaned.contains(".")) {
            int dotIdx = cleaned.indexOf(".");
            cleaned = cleaned.substring(0, dotIdx);
        }
        try {
            return LocalDateTime.parse(cleaned);
        } catch (Exception e) {
            try {
                return LocalDateTime.parse(cleaned.replace(" ", "T"));
            } catch (Exception ex) {
                log.warn("Could not parse datetime '{}', falling back to now: {}", raw, ex.getMessage());
                return LocalDateTime.now();
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // BULK MATCH SAVE  (Save as Draft / Save & Publish from UI)
    // ═══════════════════════════════════════════════════════════════

    /**
     * Unified, deferred save: persists the config and the full set of customized
     * matches together in ONE transaction (create/update config → mirror status →
     * replace matches). Any failure rolls the whole thing back, so there are never
     * orphaned configs or duplicate match rows.
     */
    @Transactional
    public SportsScheduleSaveResponse saveSchedule(SportsScheduleSaveRequest req, Long adminUserId) {
        // 1. Create or update the tournament config (joins this transaction).
        SportsTournamentConfig config = (req.configId() == null)
            ? saveTournamentConfig(req.config(), adminUserId)
            : updateTournamentConfig(req.configId(), req.config());

        // 2. Mirror the save state onto the config (same mapping as updateMatchesStatus).
        MatchStatus matchStatus = parseStatus(req.status(), MatchStatus.SCHEDULED);
        if (matchStatus == MatchStatus.PUBLISHED) {
            config.setStatus(SportsTournamentConfig.TournamentStatus.ACTIVE);
        } else if (matchStatus == MatchStatus.DRAFT) {
            config.setStatus(SportsTournamentConfig.TournamentStatus.DRAFT);
        }
        config = configRepo.save(config);
        Long configId = config.getId();

        // 3. Re-load the config as a managed entity so building matches and the
        //    response can read lazy fields (sport/community/event) within this session.
        SportsTournamentConfig managed = configRepo.findById(configId).orElseThrow(
            () -> new IllegalArgumentException("SportsTournament config not found: " + configId));

        // 4. Sync groups and build/upsert the matches (in place, avoiding foreign key violations).
        List<SportsBulkMatchSaveRequest.MatchData> matches =
            req.matches() != null ? req.matches() : List.of();
        Map<String, SportsTournamentGroup> groupMap = syncGroupsForConfig(managed, matches);

        List<SportsTournamentMatch> savedEntities = upsertMatches(managed, matches, matchStatus, groupMap);
        wireAndSaveKnockoutLinks(savedEntities);

        log.info("Unified save: config {} ({}) with {} matches", configId,
            managed.getStatus(), savedEntities.size());

        auditService.record(
            AuditAction.TOURNAMENT_SCHEDULE_SAVED,
            AuditModule.TOURNAMENT,
            "SportsTournamentConfig",
            String.valueOf(configId),
            null,
            "name=" + managed.getTournamentName() + ", status=" + managed.getStatus() + ", matches=" + savedEntities.size()
        );

        return new SportsScheduleSaveResponse(toConfigResponse(managed), savedEntities.size());
    }

    @Transactional
    public int saveMatchesBulk(Long configId, List<SportsBulkMatchSaveRequest.MatchData> matches) {
        SportsTournamentConfig config = resolveConfig(configId);
        Long effectiveConfigId = config.getId();

        Map<String, SportsTournamentGroup> groupMap = syncGroupsForConfig(config, matches);
        List<SportsTournamentMatch> savedEntities = upsertMatches(config, matches, MatchStatus.SCHEDULED, groupMap);
        wireAndSaveKnockoutLinks(savedEntities);
        log.info("Bulk-saved {} matches for config {}", savedEntities.size(), effectiveConfigId);
        return savedEntities.size();
    }

    private List<SportsTournamentMatch> upsertMatches(
            SportsTournamentConfig config,
            List<SportsBulkMatchSaveRequest.MatchData> incomingMatches,
            MatchStatus defaultStatus,
            Map<String, SportsTournamentGroup> groupMap) {

        List<SportsTournamentMatch> existing = new ArrayList<>(matchRepo.findByConfigId(config.getId()));
        if (existing.isEmpty()) {
            List<SportsTournamentMatch> newEntities = incomingMatches.stream()
                .map(m -> buildMatchEntity(config, m, groupMap))
                .peek(e -> {
                    if (e.getStatus() != MatchStatus.AUTO_ADVANCED && e.getStatus() != MatchStatus.BYE) {
                        e.setStatus(defaultStatus);
                    }
                })
                .toList();
            List<SportsTournamentMatch> saved = matchRepo.saveAll(newEntities);
            return (saved != null && !saved.isEmpty()) ? saved : newEntities;
        }

        List<SportsTournamentMatch> toSave = new ArrayList<>();
        List<SportsTournamentMatch> pool = new ArrayList<>(existing);

        for (SportsBulkMatchSaveRequest.MatchData m : incomingMatches) {
            MatchRound round = resolveMatchRound(m);
            int roundNum = resolveRoundNumber(m, round);
            Integer matchNum = m.matchNumber() != null ? m.matchNumber() : 0;
            Integer bracketSlot = m.bracketSlot();

            SportsTournamentMatch matchEntity = null;

            // 1. Match by bracketSlot + round
            if (bracketSlot != null) {
                matchEntity = pool.stream()
                    .filter(e -> Objects.equals(e.getBracketSlot(), bracketSlot) && e.getRound() == round)
                    .findFirst()
                    .orElse(null);
            }

            // 2. Match by round + matchNumber (+ group if specified)
            if (matchEntity == null && matchNum > 0) {
                matchEntity = pool.stream()
                    .filter(e -> e.getRound() == round && Objects.equals(e.getMatchNumber(), matchNum)
                        && (m.groupName() == null || e.getGroup() == null || m.groupName().equalsIgnoreCase(e.getGroup().getGroupName())))
                    .findFirst()
                    .orElse(null);
            }

            // 3. Match by roundNumber + matchNumber
            if (matchEntity == null && matchNum > 0) {
                matchEntity = pool.stream()
                    .filter(e -> Objects.equals(e.getRoundNumber(), roundNum) && Objects.equals(e.getMatchNumber(), matchNum))
                    .findFirst()
                    .orElse(null);
            }

            // 4. Match by teams if real participant names are present
            if (matchEntity == null && isRealParticipantName(m.homeName()) && isRealParticipantName(m.awayName())) {
                matchEntity = pool.stream()
                    .filter(e -> {
                        String eHome = e.getTeamA() != null ? e.getTeamA().getTeamName() : "";
                        String eAway = e.getTeamB() != null ? e.getTeamB().getTeamName() : "";
                        return (eHome.equalsIgnoreCase(m.homeName()) && eAway.equalsIgnoreCase(m.awayName()))
                            || (eHome.equalsIgnoreCase(m.awayName()) && eAway.equalsIgnoreCase(m.homeName()));
                    })
                    .findFirst()
                    .orElse(null);
            }

            // 5. Fallback: match by matchNumber alone
            if (matchEntity == null && matchNum > 0) {
                matchEntity = pool.stream()
                    .filter(e -> Objects.equals(e.getMatchNumber(), matchNum))
                    .findFirst()
                    .orElse(null);
            }

            if (matchEntity != null) {
                pool.remove(matchEntity);
                updateMatchEntity(matchEntity, config, m, groupMap, defaultStatus);
                toSave.add(matchEntity);
            } else {
                SportsTournamentMatch newMatch = buildMatchEntity(config, m, groupMap);
                if (newMatch.getStatus() != MatchStatus.AUTO_ADVANCED && newMatch.getStatus() != MatchStatus.BYE) {
                    newMatch.setStatus(defaultStatus);
                }
                toSave.add(newMatch);
            }
        }

        // Retain any remaining existing matches that are completed, live, in-progress or have results
        for (SportsTournamentMatch remaining : pool) {
            if (remaining.getStatus() == MatchStatus.COMPLETED
                    || remaining.getStatus() == MatchStatus.LIVE
                    || remaining.getStatus() == MatchStatus.IN_PROGRESS
                    || remaining.getWinner() != null) {
                toSave.add(remaining);
            } else {
                try {
                    matchRepo.delete(remaining);
                } catch (Exception ex) {
                    log.warn("Could not delete remaining match id={}: {}. Retaining it.", remaining.getId(), ex.getMessage());
                    toSave.add(remaining);
                }
            }
        }

        List<SportsTournamentMatch> saved = matchRepo.saveAll(toSave);
        return (saved != null && !saved.isEmpty()) ? saved : toSave;
    }

    private void updateMatchEntity(
            SportsTournamentMatch match,
            SportsTournamentConfig config,
            SportsBulkMatchSaveRequest.MatchData m,
            Map<String, SportsTournamentGroup> groupMap,
            MatchStatus defaultStatus) {

        // 1. Timings
        LocalDateTime scheduledAt = timeSlots.parseScheduledAt(m.matchDate(), m.matchTime());
        if (scheduledAt != null) {
            match.setScheduledAt(scheduledAt);
        }
        if (m.duration() != null && m.duration() > 0) {
            match.setDurationMinutes(m.duration());
        }

        // 2. Venue & Court
        if (m.venueId() != null) {
            venueRepo.findById(m.venueId()).ifPresent(match::setVenue);
        } else if (config.getVenue() != null && match.getVenue() == null) {
            match.setVenue(config.getVenue());
        }

        if (m.courtId() != null) {
            match.setCourt(courtRepo.findById(m.courtId()).orElse(null));
        }

        // 3. Group
        if (groupMap != null && m.groupName() != null && groupMap.containsKey(m.groupName())) {
            match.setGroup(groupMap.get(m.groupName()));
        }

        // 4. Teams - participant edits must update the associations as well as matchNotes.
        // SetupSchedule sends synthetic participant IDs (P1, P2, ...), while other
        // schedule clients may send persisted SportsAuctionTeam IDs. Resolve either
        // form and allow an explicit rename when a persisted team ID is retained.
        if (hasParticipantInput(m.homeId(), m.homeName())) {
            match.setTeamA(resolveIncomingTeam(config, m.homeId(), m.homeName(), "#6366f1"));
        }
        if (hasParticipantInput(m.awayId(), m.awayName())) {
            match.setTeamB(resolveIncomingTeam(config, m.awayId(), m.awayName(), "#f97316"));
        }

        // 5. Notes
        String notes = String.format("{\"homeName\":\"%s\",\"homeFlat\":\"%s\",\"awayName\":\"%s\",\"awayFlat\":\"%s\",\"groupName\":\"%s\"}",
            safe(m.homeName()), safe(m.homeFlat()), safe(m.awayName()), safe(m.awayFlat()), safe(m.groupName()));
        match.setMatchNotes(notes);

        // 6. Status: never regress terminal or live statuses
        if (match.getStatus() != MatchStatus.COMPLETED
                && match.getStatus() != MatchStatus.LIVE
                && match.getStatus() != MatchStatus.IN_PROGRESS
                && match.getStatus() != MatchStatus.AUTO_ADVANCED
                && match.getStatus() != MatchStatus.BYE) {
            if (defaultStatus != null && defaultStatus != MatchStatus.SCHEDULED) {
                match.setStatus(defaultStatus);
            } else if (m.status() != null && !m.status().isBlank()) {
                match.setStatus(parseStatus(m.status(), MatchStatus.SCHEDULED));
            }
        }
    }

    /**
     * Updates the status of every match for a config.
     * Used by "Save as Draft" (DRAFT) and "Save & Publish" (PUBLISHED).
     */
    @Transactional
    public int updateMatchesStatus(Long configId, String statusStr) {
        SportsTournamentConfig config = resolveConfig(configId);
        Long effectiveConfigId = config.getId();

        MatchStatus status = parseStatus(statusStr, MatchStatus.SCHEDULED);
        int updated = matchRepo.updateStatusByConfigId(effectiveConfigId, status);

        // Mirror the publish state on the parent config so listings stay in sync
        if (status == MatchStatus.PUBLISHED) {
            config.setStatus(SportsTournamentConfig.TournamentStatus.ACTIVE);
        } else if (status == MatchStatus.DRAFT) {
            config.setStatus(SportsTournamentConfig.TournamentStatus.DRAFT);
        }
        configRepo.save(config);

        log.info("Updated {} matches to status {} for config {}", updated, status, effectiveConfigId);
        return updated;
    }

    /**
     * Deletes all matches for a config — used by the "Clear" button.
     */
    @Transactional
    public int deleteMatchesByConfigId(Long configId) {
        SportsTournamentConfig config = resolveConfig(configId);
        Long effectiveConfigId = config.getId();

        List<SportsTournamentMatch> matches = matchRepo.findByConfigId(effectiveConfigId);
        boolean hasCompletedOrLive = matches.stream().anyMatch(m ->
            m.getStatus() == MatchStatus.COMPLETED || m.getStatus() == MatchStatus.LIVE || m.getStatus() == MatchStatus.IN_PROGRESS);
        if (hasCompletedOrLive) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Cannot clear tournament matches because some matches are already live, completed, or have recorded results."
            );
        }

        long count = matches.size();

        // Delete all non-cascading match child records before bulk-deleting matches
        battingPerfRepo.deleteByConfigId(effectiveConfigId);
        bowlingPerfRepo.deleteByConfigId(effectiveConfigId);
        matchInningsRepo.deleteByConfigId(effectiveConfigId);
        ballEventRepo.deleteByConfigId(effectiveConfigId);
        matchEventRepo.deleteByConfigId(effectiveConfigId);
        matchOfficialRepo.deleteByConfigId(effectiveConfigId);
        periodScoreRepo.deleteByConfigId(effectiveConfigId);
        postponementRepo.deleteByConfigId(effectiveConfigId);
        playerMatchStatsRepo.deleteByConfigId(effectiveConfigId);
        scoringCorrectionRepo.deleteByConfigId(effectiveConfigId);
        raceResultRepo.deleteByConfigId(effectiveConfigId);
        scoringCommandRepo.deleteByConfigId(effectiveConfigId);
        List<Long> matchIds = matches.stream().map(SportsTournamentMatch::getId).toList();
        if (!matchIds.isEmpty()) {
            matchStreamRepo.deleteAll(matchStreamRepo.findAllByMatchIdIn(matchIds));
        }
        scoringConfigRepo.findByConfigId(effectiveConfigId).ifPresent(scoringConfigRepo::delete);
        matchResultRepo.deleteAll(matchResultRepo.findByMatch_Config_Id(effectiveConfigId));
        matchRepo.deleteByConfigId(effectiveConfigId);
        log.info("Deleted {} matches for config {}", count, effectiveConfigId);
        return (int) count;
    }

    public void wireAndSaveKnockoutLinks(List<SportsTournamentMatch> savedEntities) {
        if (savedEntities == null || savedEntities.size() < 2) return;

        // Exclude group stages and league matches from bracket advancement wiring
        List<SportsTournamentMatch> koMatches = savedEntities.stream()
            .filter(m -> m.getRound() != MatchRound.GROUP_STAGE && m.getRound() != MatchRound.LEAGUE_MATCH && m.getRound() != MatchRound.THIRD_PLACE)
            .toList();
        if (koMatches.size() < 2) return;

        Map<Integer, List<SportsTournamentMatch>> byRound = koMatches.stream()
            .sorted(Comparator.comparingInt(m -> Objects.requireNonNullElse(m.getBracketSlot(), 0)))
            .collect(Collectors.groupingBy(m -> Objects.requireNonNullElse(m.getRoundNumber(), 1), LinkedHashMap::new, Collectors.toList()));

        List<Integer> roundNums = new ArrayList<>(byRound.keySet());
        Collections.sort(roundNums);

        boolean updated = false;
        for (int rIdx = 0; rIdx < roundNums.size() - 1; rIdx++) {
            int currentRound = roundNums.get(rIdx);
            int nextRound = roundNums.get(rIdx + 1);

            List<SportsTournamentMatch> currentMatches = byRound.get(currentRound);
            List<SportsTournamentMatch> nextMatches = byRound.get(nextRound);

            if (currentMatches == null || nextMatches == null || nextMatches.isEmpty()) continue;

            for (int i = 0; i < currentMatches.size(); i++) {
                SportsTournamentMatch cur = currentMatches.get(i);
                int targetIdx = Math.min(i / 2, nextMatches.size() - 1);
                SportsTournamentMatch nxt = nextMatches.get(targetIdx);

                if (nxt != null && nxt.getId() != null) {
                    cur.setWinnerAdvancesToMatchId(nxt.getId());
                    if (i % 2 == 0) {
                        nxt.setWinnerFeedFromMatchA(cur.getId());
                    } else {
                        nxt.setWinnerFeedFromMatchB(cur.getId());
                    }
                    updated = true;
                }
            }
        }

        if (updated) {
            matchRepo.saveAll(koMatches);
            log.info("Wired winnerAdvancesToMatchId links for {} knockout matches", koMatches.size());
        }
    }

    private Map<String, SportsTournamentGroup> syncGroupsForConfig(SportsTournamentConfig config, List<SportsBulkMatchSaveRequest.MatchData> matches) {
        Map<String, SportsTournamentGroup> groupMap = new HashMap<>();
        List<SportsTournamentGroup> existing = groupRepo.findByConfigIdOrderByGroupOrder(config.getId());
        for (SportsTournamentGroup g : existing) {
            groupMap.put(g.getGroupName(), g);
        }
        int nextOrder = existing.size() + 1;
        for (SportsBulkMatchSaveRequest.MatchData m : matches) {
            String gName = m.groupName();
            if (gName != null && !gName.isBlank() &&
                ("GROUP".equalsIgnoreCase(m.stage()) || "ROUND_ROBIN".equalsIgnoreCase(m.stage()) || gName.startsWith("Group") || gName.startsWith("Pool"))) {
                if (!groupMap.containsKey(gName)) {
                    SportsTournamentGroup grp = SportsTournamentGroup.builder()
                        .config(config)
                        .groupName(gName)
                        .groupOrder(nextOrder++)
                        .build();
                    grp = groupRepo.save(grp);
                    groupMap.put(gName, grp);
                }
            }
        }

        // Pre-seed standings rows for teams in each group to prevent NPE on first match completion
        for (SportsBulkMatchSaveRequest.MatchData m : matches) {
            String gName = m.groupName();
            if (gName != null && groupMap.containsKey(gName)) {
                SportsTournamentGroup grp = groupMap.get(gName);
                SportsAuctionTeam teamA = tryResolveTeam(m.homeId());
                SportsAuctionTeam teamB = tryResolveTeam(m.awayId());
                if (teamA != null && standingRepo.findByGroupIdAndTeamId(grp.getId(), teamA.getId()) == null) {
                    standingRepo.save(SportsGroupTeamStanding.builder()
                        .group(grp).team(teamA).seedRank(0)
                        .played(0).won(0).lost(0).drawn(0).points(0).netRunRate(0.0)
                        .build());
                }
                if (teamB != null && standingRepo.findByGroupIdAndTeamId(grp.getId(), teamB.getId()) == null) {
                    standingRepo.save(SportsGroupTeamStanding.builder()
                        .group(grp).team(teamB).seedRank(0)
                        .played(0).won(0).lost(0).drawn(0).points(0).netRunRate(0.0)
                        .build());
                }
            }
        }

        return groupMap;
    }

    private SportsTournamentMatch buildMatchEntity(SportsTournamentConfig config, SportsBulkMatchSaveRequest.MatchData m) {
        return buildMatchEntity(config, m, null);
    }

    private SportsTournamentMatch buildMatchEntity(
            SportsTournamentConfig config,
            SportsBulkMatchSaveRequest.MatchData m,
            Map<String, SportsTournamentGroup> groupMap) {

        MatchRound round = resolveMatchRound(m);
        int roundNumber = resolveRoundNumber(m, round);

        SportsAuctionTeam teamA = tryResolveTeam(m.homeId());
        SportsAuctionTeam teamB = tryResolveTeam(m.awayId());
        if (teamA == null && isRealParticipantName(m.homeName())) {
            teamA = resolveOrCreateTeam(config, m.homeName(), "#6366f1");
        }
        if (teamB == null && isRealParticipantName(m.awayName())) {
            teamB = resolveOrCreateTeam(config, m.awayName(), "#f97316");
        }

        LocalDateTime scheduledAt = timeSlots.parseScheduledAt(m.matchDate(), m.matchTime());

        // Store names + flats + group context in matchNotes so they survive even without linked team entities
        String notes = String.format("{\"homeName\":\"%s\",\"homeFlat\":\"%s\",\"awayName\":\"%s\",\"awayFlat\":\"%s\",\"groupName\":\"%s\"}",
            safe(m.homeName()), safe(m.homeFlat()), safe(m.awayName()), safe(m.awayFlat()), safe(m.groupName()));

        SportsVenue venue = config.getVenue();
        if (m.venueId() != null) {
            venue = venueRepo.findById(m.venueId()).orElse(config.getVenue());
        }

        SportsCourt court = null;
        if (m.courtId() != null) {
            court = courtRepo.findById(m.courtId()).orElse(null);
        }

        SportsTournamentGroup group = null;
        if (groupMap != null && m.groupName() != null) {
            group = groupMap.get(m.groupName());
        }

        return SportsTournamentMatch.builder()
            .config(config)
            .community(config.getCommunity())
            .group(group)
            .round(round)
            .roundNumber(roundNumber)
            .bracketSlot(m.bracketSlot() != null ? m.bracketSlot() : 0)
            .matchNumber(m.matchNumber() != null ? m.matchNumber() : 0)
            .teamA(teamA)
            .teamB(teamB)
            .scheduledAt(scheduledAt)
            .durationMinutes(m.duration() != null ? m.duration() : 60)
            .venue(venue)
            .court(court)
            .status(parseStatus(m.status(), MatchStatus.SCHEDULED))
            .matchNotes(notes)
            .build();
    }

    /** Safely parse an incoming status string into a MatchStatus, falling back to a default. */
    private MatchStatus parseStatus(String status, MatchStatus fallback) {
        if (status == null || status.isBlank()) return fallback;
        try {
            return MatchStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Unknown match status '{}', defaulting to {}", status, fallback);
            return fallback;
        }
    }

    private MatchRound resolveMatchRound(SportsBulkMatchSaveRequest.MatchData m) {
        if (m.round() != null && !m.round().isBlank()) {
            String rNorm = m.round().trim().toUpperCase().replace(" ", "_").replace("-", "_");
            try {
                return MatchRound.valueOf(rNorm);
            } catch (IllegalArgumentException ignored) {}

            if (rNorm.contains("ROUND_OF_16") || rNorm.contains("R16") || rNorm.equals("ROUND_1")) {
                return MatchRound.ROUND_OF_16;
            }
            if (rNorm.contains("ROUND_OF_32") || rNorm.contains("R32") || rNorm.equals("ROUND_2")) {
                return MatchRound.ROUND_OF_32;
            }
            if (rNorm.contains("ROUND_OF_64") || rNorm.contains("R64")) {
                return MatchRound.ROUND_OF_64;
            }
            if (rNorm.contains("QUARTER") || rNorm.contains("QF")) {
                return MatchRound.QUARTER_FINAL;
            }
            if (rNorm.contains("SEMI") || rNorm.contains("SF")) {
                return MatchRound.SEMI_FINAL;
            }
            if (rNorm.equals("FINAL") || rNorm.equals("GRAND_FINAL")) {
                return MatchRound.FINAL;
            }
            if (rNorm.contains("THIRD") || rNorm.contains("3RD") || rNorm.contains("BRONZE")) {
                return MatchRound.THIRD_PLACE;
            }
        }

        String name = (m.groupName() != null ? m.groupName() : "").trim().toUpperCase();
        if (name.contains("THIRD_PLACE") || name.contains("3RD PLACE") || name.contains("THIRD PLACE") || name.contains("BRONZE")) {
            return MatchRound.THIRD_PLACE;
        }
        if (name.contains("SEMI") || name.contains("SF")) {
            return MatchRound.SEMI_FINAL;
        }
        if (name.contains("QUARTER") || name.contains("QF")) {
            return MatchRound.QUARTER_FINAL;
        }
        if (name.contains("ROUND OF 16") || name.contains("ROUND_OF_16") || name.contains("R16") || name.matches(".*ROUND\\s*1(\\s+MATCH.*)?$")) {
            return MatchRound.ROUND_OF_16;
        }
        if (name.contains("ROUND OF 32") || name.contains("ROUND_OF_32") || name.contains("R32") || name.matches(".*ROUND\\s*2(\\s+MATCH.*)?$")) {
            return MatchRound.ROUND_OF_32;
        }
        if (name.contains("ROUND OF 64") || name.contains("ROUND_OF_64") || name.contains("R64")) {
            return MatchRound.ROUND_OF_64;
        }
        if (name.equals("FINAL") || name.equals("GRAND FINAL") || name.startsWith("FINAL ") || name.endsWith(" FINAL")) {
            return MatchRound.FINAL;
        }

        if (m.stage() == null) return MatchRound.LEAGUE_MATCH;
        return switch (m.stage().toUpperCase()) {
            case "GROUP"       -> MatchRound.GROUP_STAGE;
            case "ROUND_ROBIN" -> MatchRound.LEAGUE_MATCH;
            case "PLAYOFF"     -> MatchRound.SEMI_FINAL;
            case "KNOCKOUT"    -> (m.roundNumber() != null && m.roundNumber() == 1) ? MatchRound.ROUND_OF_16 : MatchRound.QUARTER_FINAL;
            default            -> MatchRound.LEAGUE_MATCH;
        };
    }

    private int resolveRoundNumber(SportsBulkMatchSaveRequest.MatchData m, MatchRound round) {
        if (m.roundNumber() != null && m.roundNumber() > 0) {
            return m.roundNumber();
        }
        return switch (round) {
            case ROUND_OF_64        -> 1;
            case ROUND_OF_32        -> 2;
            case ROUND_OF_16        -> 3;
            case QUARTER_FINAL      -> 4;
            case SEMI_FINAL         -> 5;
            case FINAL, THIRD_PLACE -> 6;
            case GROUP_STAGE, LEAGUE_MATCH -> 1;
            default                 -> 1;
        };
    }


    private SportsAuctionTeam tryResolveTeam(String id) {
        if (id == null || id.isBlank() || "TBD".equalsIgnoreCase(id) || "dummy".equalsIgnoreCase(id)) return null;
        try {
            long teamId = Long.parseLong(id);
            return teamRepo.findById(teamId).orElse(null);
        } catch (NumberFormatException e) {
            log.debug("Non-numeric team id '{}', skipping team resolution", id);
            return null;
        }
    }

    private String safe(String s) {
        return s == null ? "" : s.replace("\"", "'");
    }

    private boolean isRealParticipantName(String name) {
        return name != null && !name.isBlank() && !"TBD".equalsIgnoreCase(name)
                && !"BYE".equalsIgnoreCase(name) && !"dummy".equalsIgnoreCase(name);
    }

    private boolean hasParticipantInput(String participantId, String participantName) {
        return (participantId != null && !participantId.isBlank())
                || (participantName != null && !participantName.isBlank());
    }

    private SportsAuctionTeam resolveIncomingTeam(
            SportsTournamentConfig config, String participantId, String participantName, String defaultColor) {
        SportsAuctionTeam team = tryResolveTeam(participantId);
        if (team != null) {
            if (isRealParticipantName(participantName)) {
                String updatedName = participantName.trim();
                if (!updatedName.equals(team.getTeamName())) {
                    team.setTeamName(updatedName);
                    team = teamRepo.save(team);
                }
            }
            return team;
        }
        return isRealParticipantName(participantName)
                ? resolveOrCreateTeam(config, participantName, defaultColor)
                : null;
    }

    private SportsAuctionTeam resolveOrCreateTeam(SportsTournamentConfig config, String teamName, String defaultColor) {
        if (!isRealParticipantName(teamName)) return null;
        String cleanName = teamName.trim();

        Long eventId = (config != null && config.getEvent() != null)
                ? config.getEvent().getId()
                : null;

        if (eventId != null) {
            List<SportsAuctionTeam> existing = teamRepo.findByEventIdOrderByTeamName(eventId);
            for (SportsAuctionTeam t : existing) {
                if (t.getTeamName() != null && t.getTeamName().equalsIgnoreCase(cleanName)) {
                    return t;
                }
            }
        }

        if (config != null && config.getId() != null) {
            List<SportsAuctionTeam> existingCfg = teamRepo.findByConfigIdOrderByTeamName(config.getId());
            for (SportsAuctionTeam t : existingCfg) {
                if (t.getTeamName() != null && t.getTeamName().equalsIgnoreCase(cleanName)) {
                    return t;
                }
            }
        }

        SportsAuctionTeam newTeam = SportsAuctionTeam.builder()
                .community(config != null ? config.getCommunity() : null)
                .event(config != null ? config.getEvent() : null)
                .teamName(cleanName)
                .totalBudget(0L)
                .remainingBudget(0L)
                .spent(0L)
                .colorHex(defaultColor)
                .build();
        return teamRepo.save(newTeam);
    }
}
