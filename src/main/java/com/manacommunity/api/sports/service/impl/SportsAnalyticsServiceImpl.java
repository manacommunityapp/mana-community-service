package com.manacommunity.api.sports.service.impl;
import com.manacommunity.api.sports.dto.SportsAnalyticsResponse.*;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsEventStatus;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.model.SportsTournamentPlayerPayment;
import com.manacommunity.api.sports.model.SportsVenue;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.sports.repository.SportsVenueRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import org.springframework.data.domain.PageRequest;


import com.manacommunity.api.sports.dto.SportsAnalyticsResponse;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.sports.service.SportsAnalyticsCacheService;
import com.manacommunity.api.sports.service.SportsAnalyticsService;
import com.manacommunity.api.user.model.AppUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.time.LocalDate;
import java.util.stream.Collectors;

import static com.manacommunity.api.constants.PermissionConstants.ROLE_SUPER_ADMIN;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsAnalyticsServiceImpl implements SportsAnalyticsService {

    private final SportsTournamentRepository tournamentRepo;
    private final SportsEventRepository eventRepo;
    private final SportsEventRegistrationRepository registrationRepo;
    private final SportsVenueRepository venueRepo;
    private final SportsAuctionConfigRepository auctionConfigRepo;
    private final SportsAuctionTeamRepository auctionTeamRepo;
    private final SportsAuctionPlayerRepository auctionPlayerRepo;
    private final SportsTournamentMatchRepository matchRepo;

    @Autowired(required = false)
    private SportsAnalyticsCacheService analyticsCacheService;

    @PersistenceContext
    private EntityManager em;

    @Override
    @Transactional(readOnly = true)
    public SportsAnalyticsResponse getAnalytics(AppUser user, Long requestedCommunityId) {
        return getAnalytics(user, requestedCommunityId, null, null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public SportsAnalyticsResponse getAnalytics(AppUser user, Long requestedCommunityId, Long sportId, LocalDate fromDate, LocalDate toDate) {
        boolean isSuperAdmin = user != null && user.hasRole(ROLE_SUPER_ADMIN);
        Long targetCommunityId = isSuperAdmin ? requestedCommunityId
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : requestedCommunityId);

        if (analyticsCacheService != null) {
            return analyticsCacheService.getAnalytics(targetCommunityId, sportId, fromDate, toDate,
                    () -> computeAnalyticsFromDb(targetCommunityId, sportId, fromDate, toDate));
        }
        return computeAnalyticsFromDb(targetCommunityId, sportId, fromDate, toDate);
    }

    private SportsAnalyticsResponse computeAnalyticsFromDb(Long targetCommunityId, Long sportId, LocalDate fromDate, LocalDate toDate) {
        boolean filtersApplied = sportId != null || fromDate != null || toDate != null;

        // 1. Fetch Tournaments
        List<SportsTournament> tournaments = targetCommunityId == null
                ? tournamentRepo.findAll()
                : tournamentRepo.findByEventCommunityIdOrderByCreatedAtDesc(targetCommunityId);

        // 2. Fetch Events
        List<SportsEvent> events = targetCommunityId == null
                ? eventRepo.findAll()
                : eventRepo.findByCommunityIdOrderByEventDateStartDesc(targetCommunityId);

        if (filtersApplied) {
            events = events.stream()
                    .filter(e -> sportId == null || (e.getSport() != null && sportId.equals(e.getSport().getId())))
                    .filter(e -> matchesDateRange(e, fromDate, toDate))
                    .toList();
            Set<Long> matchingEventIds = events.stream().map(SportsEvent::getId).collect(Collectors.toSet());
            tournaments = tournaments.stream()
                    .filter(t -> t.getSportsEvents() != null && t.getSportsEvents().stream()
                            .anyMatch(e -> matchingEventIds.contains(e.getId())))
                    .toList();
        }

        long activeTournaments = tournaments.stream()
                .filter(t -> t.getRegistrationStatus() == SportsEventStatus.REGISTRATION_OPEN
                        || t.getRegistrationStatus() == SportsEventStatus.LIVE)
                .count();

        long activeEvents = events.stream()
                .filter(e -> Boolean.TRUE.equals(e.getActive()))
                .count();

        // 3. Fetch Registrations
        List<SportsEventRegistration> registrations = targetCommunityId == null
                ? registrationRepo.findAll()
                : registrationRepo.findByCommunityId(targetCommunityId);
        if (filtersApplied) {
            Set<Long> matchingEventIds = events.stream().map(SportsEvent::getId).collect(Collectors.toSet());
            registrations = registrations.stream()
                    .filter(r -> r.getEvent() != null && matchingEventIds.contains(r.getEvent().getId()))
                    .toList();
        }

        long totalRegistrations = registrations.size();
        long confirmedRegistrations = registrations.stream()
                .filter(r -> r.getStatus() == SportsEventRegistration.RegistrationStatus.CONFIRMED)
                .count();
        long pendingRegistrations = registrations.stream()
                .filter(r -> r.getStatus() == SportsEventRegistration.RegistrationStatus.REGISTERED
                        || r.getStatus() == SportsEventRegistration.RegistrationStatus.PENDING)
                .count();

        // Distinct participants
        Set<String> uniqueParticipantKeys = new HashSet<>();
        for (SportsEventRegistration r : registrations) {
            if (r.getFamilyMember() != null) {
                uniqueParticipantKeys.add("FM-" + r.getFamilyMember().getId());
            } else if (r.getUser() != null) {
                uniqueParticipantKeys.add("U-" + r.getUser().getId());
            } else if (r.getPlayerName() != null) {
                uniqueParticipantKeys.add("NAME-" + r.getPlayerName());
            }
        }
        long uniqueParticipants = uniqueParticipantKeys.size();

        // 4. Fetch Venues
        List<SportsVenue> venues = targetCommunityId == null
                ? venueRepo.findAll()
                : venueRepo.findAll().stream()
                .filter(v -> v.getCommunity() != null && targetCommunityId.equals(v.getCommunity().getId()))
                .toList();
        if (filtersApplied) {
            Set<Long> matchingVenueIds = events.stream().filter(e -> e.getVenue() != null)
                    .map(e -> e.getVenue().getId()).collect(Collectors.toSet());
            venues = venues.stream().filter(v -> matchingVenueIds.contains(v.getId())).toList();
        }

        OverviewMetrics overview = new OverviewMetrics(
                tournaments.size(),
                activeTournaments,
                events.size(),
                activeEvents,
                totalRegistrations,
                confirmedRegistrations,
                pendingRegistrations,
                uniqueParticipants,
                venues.size()
        );

        // 5. Sport Participation Breakdown
        Map<Long, List<SportsEvent>> eventsBySport = events.stream()
                .filter(e -> e.getSport() != null)
                .collect(Collectors.groupingBy(e -> e.getSport().getId()));

        Map<Long, List<SportsEventRegistration>> regBySport = registrations.stream()
                .filter(r -> r.getEvent() != null && r.getEvent().getSport() != null)
                .collect(Collectors.groupingBy(r -> r.getEvent().getSport().getId()));

        Set<Long> allSportIds = new HashSet<>();
        allSportIds.addAll(eventsBySport.keySet());
        allSportIds.addAll(regBySport.keySet());

        List<SportParticipationMetric> sportParticipation = new ArrayList<>();
        for (Long sId : allSportIds) {
            List<SportsEvent> sportEvents = eventsBySport.getOrDefault(sId, List.of());
            List<SportsEventRegistration> sportRegs = regBySport.getOrDefault(sId, List.of());
            SportsMeta sportMeta = !sportEvents.isEmpty() ? sportEvents.get(0).getSport()
                    : (!sportRegs.isEmpty() ? sportRegs.get(0).getEvent().getSport() : null);

            String sportName = sportMeta != null ? sportMeta.getName() : "Sport #" + sId;
            String icon = sportMeta != null ? sportMeta.getIcon() : "🏅";
            long sConfirmed = sportRegs.stream()
                    .filter(r -> r.getStatus() == SportsEventRegistration.RegistrationStatus.CONFIRMED)
                    .count();

            sportParticipation.add(new SportParticipationMetric(
                    sId, sportName, icon, sportEvents.size(), sportRegs.size(), sConfirmed
            ));
        }
        sportParticipation.sort((a, b) -> Long.compare(b.totalRegistrations(), a.totalRegistrations()));

        // 6. Registration Status Breakdown
        Map<SportsEventRegistration.RegistrationStatus, Long> statusCounts = registrations.stream()
                .filter(r -> r.getStatus() != null)
                .collect(Collectors.groupingBy(SportsEventRegistration::getStatus, Collectors.counting()));

        List<RegistrationStatusMetric> registrationStatuses = new ArrayList<>();
        for (Map.Entry<SportsEventRegistration.RegistrationStatus, Long> entry : statusCounts.entrySet()) {
            double pct = totalRegistrations > 0 ? (entry.getValue() * 100.0 / totalRegistrations) : 0.0;
            registrationStatuses.add(new RegistrationStatusMetric(
                    entry.getKey().name(), entry.getValue(), Math.round(pct * 10.0) / 10.0
            ));
        }

        // 7. Gender Breakdown
        long maleCount = 0;
        long femaleCount = 0;
        long otherCount = 0;
        for (SportsEventRegistration r : registrations) {
            String gender = null;
            if (r.getFamilyMember() != null && r.getFamilyMember().getGender() != null) {
                gender = r.getFamilyMember().getGender();
            } else if (r.getUser() != null && r.getUser().getGender() != null) {
                gender = r.getUser().getGender();
            }
            if (gender != null) {
                if (gender.equalsIgnoreCase("MALE") || gender.equalsIgnoreCase("M")) {
                    maleCount++;
                } else if (gender.equalsIgnoreCase("FEMALE") || gender.equalsIgnoreCase("F")) {
                    femaleCount++;
                } else {
                    otherCount++;
                }
            }
        }
        long totalGenderKnown = maleCount + femaleCount + otherCount;
        double malePct = totalGenderKnown > 0 ? (maleCount * 100.0 / totalGenderKnown) : 0.0;
        double femalePct = totalGenderKnown > 0 ? (femaleCount * 100.0 / totalGenderKnown) : 0.0;
        GenderBreakdown genderBreakdown = new GenderBreakdown(
                maleCount, femaleCount, otherCount,
                Math.round(malePct * 10.0) / 10.0,
                Math.round(femalePct * 10.0) / 10.0
        );

        // 8. Age Group Breakdown
        long kidsU12 = 0;
        long youth13_19 = 0;
        long adults20_50 = 0;
        long seniors50Plus = 0;

        for (SportsEventRegistration r : registrations) {
            Integer age = r.getAge();
            if (age == null && r.getFamilyMember() != null) {
                age = r.getFamilyMember().getAge();
            }
            if (age != null && age > 0) {
                if (age <= 12) kidsU12++;
                else if (age <= 19) youth13_19++;
                else if (age <= 50) adults20_50++;
                else seniors50Plus++;
            }
        }
        AgeGroupBreakdown ageGroupBreakdown = new AgeGroupBreakdown(
                kidsU12, youth13_19, adults20_50, seniors50Plus
        );

        // 9. Top Tournaments Metric
        Map<Long, List<SportsEventRegistration>> regByEvent = registrations.stream()
                .filter(r -> r.getEvent() != null)
                .collect(Collectors.groupingBy(r -> r.getEvent().getId()));

        List<TournamentMetric> topTournaments = new ArrayList<>();
        for (SportsTournament t : tournaments) {
            long tRegCount = 0;
            long tConfirmedCount = 0;
            int maxCap = t.getMaxParticipants() != null ? t.getMaxParticipants() : 0;

            if (t.getSportsEvents() != null) {
                for (SportsEvent se : t.getSportsEvents()) {
                    List<SportsEventRegistration> eRegs = regByEvent.getOrDefault(se.getId(), List.of());
                    tRegCount += eRegs.size();
                    tConfirmedCount += eRegs.stream()
                            .filter(r -> r.getStatus() == SportsEventRegistration.RegistrationStatus.CONFIRMED)
                            .count();
                }
            }
            double occupancy = maxCap > 0 ? (tConfirmedCount * 100.0 / maxCap) : 0.0;
            topTournaments.add(new TournamentMetric(
                    t.getId(),
                    t.getName(),
                    t.getRegistrationStatus() != null ? t.getRegistrationStatus().name() : "UNKNOWN",
                    maxCap,
                    tRegCount,
                    tConfirmedCount,
                    Math.round(occupancy * 10.0) / 10.0
            ));
        }
        topTournaments.sort((a, b) -> Long.compare(b.totalRegistrations(), a.totalRegistrations()));

        // 10. Venue Utilization
        Map<Long, Long> eventsByVenue = events.stream()
                .filter(e -> e.getVenue() != null)
                .collect(Collectors.groupingBy(e -> e.getVenue().getId(), Collectors.counting()));

        List<VenueUtilizationMetric> venueUtilization = new ArrayList<>();
        for (SportsVenue v : venues) {
            long eCount = eventsByVenue.getOrDefault(v.getId(), 0L);
            long courtCount = v.getCourts() != null ? v.getCourts().size() : 0;
            venueUtilization.add(new VenueUtilizationMetric(v.getId(), v.getName(), eCount, courtCount));
        }

        // 11. Auction Analytics
        List<SportsAuctionConfig> auctionConfigs = targetCommunityId == null
                ? auctionConfigRepo.findAll()
                : auctionConfigRepo.findByCreatedByCommunityIdOrderByCreatedAtDesc(targetCommunityId);
        if (filtersApplied) {
            Set<Long> matchingEventIds = events.stream().map(SportsEvent::getId).collect(Collectors.toSet());
            auctionConfigs = auctionConfigs.stream()
                    .filter(cfg -> cfg.getEvent() != null && matchingEventIds.contains(cfg.getEvent().getId()))
                    .toList();
        }

        long totalTeams = 0;
        long totalPlayers = 0;
        long totalBudget = 0;
        long totalSpent = 0;

        for (SportsAuctionConfig cfg : auctionConfigs) {
            List<SportsAuctionTeam> teams = auctionTeamRepo.findByConfigIdOrderByTeamName(cfg.getId());
            totalTeams += teams.size();
            for (SportsAuctionTeam team : teams) {
                totalBudget += (team.getTotalBudget() != null ? team.getTotalBudget() : 0L);
                totalSpent += (team.getSpent() != null ? team.getSpent() : 0L);
            }
            totalPlayers += auctionPlayerRepo.countByConfigId(cfg.getId());
        }

        AuctionAnalytics auctionSummary = new AuctionAnalytics(
                auctionConfigs.size(), totalTeams, totalPlayers, totalBudget, totalSpent
        );

        return new SportsAnalyticsResponse(
                overview,
                sportParticipation,
                registrationStatuses,
                genderBreakdown,
                ageGroupBreakdown,
                topTournaments,
                venueUtilization,
                auctionSummary
        );
    }

    private boolean matchesDateRange(SportsEvent event, LocalDate fromDate, LocalDate toDate) {
        LocalDate eventStart = event.getEventDateStart();
        LocalDate eventEnd = event.getEventDateEnd();
        if (eventStart == null && event.getTournament() != null) eventStart = event.getTournament().getEventDateStart();
        if (eventEnd == null && event.getTournament() != null) eventEnd = event.getTournament().getEventDateEnd();
        if (fromDate != null && eventEnd != null && eventEnd.isBefore(fromDate)) return false;
        if (toDate != null && eventStart != null && eventStart.isAfter(toDate)) return false;
        return true;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EventReadinessMetric> getEventReadiness(AppUser user, Long requestedCommunityId, Long sportId) {
        boolean isSuperAdmin = user != null && user.hasRole(ROLE_SUPER_ADMIN);
        Long targetCommunityId = isSuperAdmin ? requestedCommunityId
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : requestedCommunityId);

        List<SportsEvent> events = targetCommunityId == null
                ? eventRepo.findAll()
                : eventRepo.findByCommunityIdOrderByEventDateStartDesc(targetCommunityId);
        if (sportId != null) {
            events = events.stream()
                    .filter(e -> e.getSport() != null && sportId.equals(e.getSport().getId()))
                    .toList();
        }

        List<SportsEventRegistration> regs = targetCommunityId == null
                ? registrationRepo.findAll()
                : registrationRepo.findByCommunityId(targetCommunityId);
        Map<Long, List<SportsEventRegistration>> regByEvent = regs.stream()
                .filter(r -> r.getEvent() != null)
                .collect(Collectors.groupingBy(r -> r.getEvent().getId()));

        List<EventReadinessMetric> result = new ArrayList<>();
        for (SportsEvent e : events) {
            List<SportsEventRegistration> eRegs = regByEvent.getOrDefault(e.getId(), List.of());
            long confirmed = eRegs.stream()
                    .filter(r -> r.getStatus() == SportsEventRegistration.RegistrationStatus.CONFIRMED)
                    .count();
            long pending = eRegs.stream()
                    .filter(r -> r.getStatus() == SportsEventRegistration.RegistrationStatus.PENDING)
                    .count();
            int target = e.getMaxParticipants() != null && e.getMaxParticipants() > 0
                    ? e.getMaxParticipants()
                    : (e.getMinPlayers() != null && e.getMinPlayers() > 0 ? e.getMinPlayers() : 0);
            int gap = target > 0 ? Math.max(0, target - (int) confirmed) : 0;
            int progress = target > 0 ? Math.min(100, (int) Math.round((confirmed * 100.0) / target)) : (confirmed > 0 ? 100 : 0);

            boolean venueAssigned = e.getVenue() != null;
            List<String> missing = new ArrayList<>();
            if (!venueAssigned) missing.add("Venue not assigned");
            if (target > 0 && gap > 0) missing.add("Need " + gap + " more confirmed entries");
            if (pending > 0) missing.add(pending + " pending approvals");
            if (e.getStatus() == SportsEventStatus.DRAFT) missing.add("Event still in DRAFT");

            String readinessStatus = missing.isEmpty() && confirmed > 0
                    ? "READY"
                    : (progress >= 75 && venueAssigned ? "ALMOST_READY" : "NEEDS_ATTENTION");

            result.add(new EventReadinessMetric(
                    e.getId(),
                    e.getName(),
                    e.getSport() != null ? e.getSport().getName() : "Sports",
                    e.getStatus() != null ? e.getStatus().name() : "UNKNOWN",
                    venueAssigned,
                    venueAssigned ? e.getVenue().getName() : null,
                    target,
                    confirmed,
                    pending,
                    gap,
                    progress,
                    readinessStatus,
                    missing
            ));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public SchedulingAnalytics getSchedulingAnalytics(AppUser user, Long requestedCommunityId, Long sportId) {
        boolean isSuperAdmin = user != null && user.hasRole(ROLE_SUPER_ADMIN);
        Long targetCommunityId = isSuperAdmin ? requestedCommunityId
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : requestedCommunityId);

        List<SportsTournamentMatch> matches = targetCommunityId == null
                ? matchRepo.findAll()
                : matchRepo.findPageByCommunityId(targetCommunityId, PageRequest.of(0, 500)).getContent();
        if (sportId != null) {
            matches = matches.stream()
                    .filter(m -> m.getConfig() != null && m.getConfig().getSport() != null
                            && sportId.equals(m.getConfig().getSport().getId()))
                    .toList();
        }

        long total = matches.size();
        long completed = matches.stream().filter(m -> m.getStatus() == MatchStatus.COMPLETED
                || m.getStatus() == MatchStatus.FORFEITED || m.getStatus() == MatchStatus.WALKOVER).count();
        long live = matches.stream().filter(m -> m.getStatus() == MatchStatus.LIVE
                || m.getStatus() == MatchStatus.IN_PROGRESS).count();
        long rescheduled = matches.stream().filter(m -> m.getStatus() == MatchStatus.RESCHEDULED).count();
        long scheduled = matches.stream().filter(m -> m.getStatus() == MatchStatus.SCHEDULED
                || m.getStatus() == MatchStatus.PUBLISHED || m.getStatus() == MatchStatus.CONFIRMED).count();
        long pendingResults = matches.stream().filter(m -> (m.getStatus() == MatchStatus.LIVE
                || m.getStatus() == MatchStatus.IN_PROGRESS
                || m.getStatus() == MatchStatus.SCHEDULED)
                && m.getScheduledAt() != null && m.getScheduledAt().isBefore(java.time.LocalDateTime.now())).count();

        Map<String, List<SportsTournamentMatch>> byStage = matches.stream()
                .collect(Collectors.groupingBy(m -> {
                    if (m.getRound() == null) return "OTHER";
                    String r = m.getRound().name().toUpperCase(Locale.ROOT);
                    if (r.contains("FINAL") && !r.contains("SEMI") && !r.contains("QUARTER")) return "FINAL";
                    if (r.contains("SEMI")) return "SEMI_FINAL";
                    if (r.contains("QUARTER")) return "QUARTER_FINAL";
                    if (r.contains("GROUP") || r.contains("LEAGUE") || r.contains("POOL") || r.contains("ROUND")) return "GROUP";
                    return r;
                }, LinkedHashMap::new, Collectors.toList()));

        List<StageSchedulingMetric> stageBreakdown = new ArrayList<>();
        for (Map.Entry<String, List<SportsTournamentMatch>> entry : byStage.entrySet()) {
            List<SportsTournamentMatch> list = entry.getValue();
            long sCompleted = list.stream().filter(m -> m.getStatus() == MatchStatus.COMPLETED
                    || m.getStatus() == MatchStatus.FORFEITED || m.getStatus() == MatchStatus.WALKOVER).count();
            long sLive = list.stream().filter(m -> m.getStatus() == MatchStatus.LIVE
                    || m.getStatus() == MatchStatus.IN_PROGRESS).count();
            long sScheduled = list.stream().filter(m -> m.getStatus() == MatchStatus.SCHEDULED
                    || m.getStatus() == MatchStatus.PUBLISHED || m.getStatus() == MatchStatus.CONFIRMED).count();
            long sPending = Math.max(0, list.size() - sCompleted - sLive);
            stageBreakdown.add(new StageSchedulingMetric(entry.getKey(), list.size(), sCompleted, sLive, sScheduled, sPending));
        }

        return new SchedulingAnalytics(total, scheduled, live, completed, rescheduled, pendingResults, stageBreakdown);
    }

    @Override
    @Transactional(readOnly = true)
    public CricketAnalyticsSummary getCricketAnalytics(AppUser user, Long requestedCommunityId) {
        boolean isSuperAdmin = user != null && user.hasRole(ROLE_SUPER_ADMIN);
        Long targetCommunityId = isSuperAdmin ? requestedCommunityId
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : requestedCommunityId);

        if (analyticsCacheService != null) {
            return analyticsCacheService.getCricketAnalytics(targetCommunityId,
                    () -> computeCricketAnalyticsFromDb(targetCommunityId));
        }
        return computeCricketAnalyticsFromDb(targetCommunityId);
    }

    private CricketAnalyticsSummary computeCricketAnalyticsFromDb(Long targetCommunityId) {
        if (em == null) {
            return new CricketAnalyticsSummary(0, List.of(), List.of(), List.of(), List.of(), List.of());
        }

        String commFilter = targetCommunityId != null ? "WHERE stm.community_id = :cid " : "";

        jakarta.persistence.Query countQ = em.createNativeQuery(
                "SELECT COUNT(DISTINCT cs.id) FROM cricket_scorecard cs " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " + commFilter);
        if (targetCommunityId != null) countQ.setParameter("cid", targetCommunityId);
        long totalScorecards = ((Number) countQ.getSingleResult()).longValue();
        if (totalScorecards == 0) {
            return new CricketAnalyticsSummary(0, List.of(), List.of(), List.of(), List.of(), List.of());
        }

        // 1. SQL-aggregated batting leaderboard (top 25)
        jakarta.persistence.Query batQ = em.createNativeQuery(
                "SELECT MAX(be.player_name) AS player_name, MAX(be.player_id) AS player_id, " +
                "COALESCE(MAX(NULLIF(TRIM(be.batting_team_name), '')), '—') AS team_name, " +
                "COUNT(DISTINCT cs.match_id) AS matches, COUNT(*) AS innings, " +
                "SUM(CASE WHEN be.is_not_out THEN 1 ELSE 0 END) AS not_outs, " +
                "COALESCE(SUM(be.runs), 0) AS runs, COALESCE(SUM(be.balls), 0) AS balls, " +
                "COALESCE(SUM(be.fours), 0) AS fours, COALESCE(SUM(be.sixes), 0) AS sixes, " +
                "COALESCE(MAX(be.runs), 0) AS high_score, " +
                "SUM(CASE WHEN be.runs >= 100 THEN 1 ELSE 0 END) AS hundreds, " +
                "SUM(CASE WHEN be.runs >= 50 AND be.runs < 100 THEN 1 ELSE 0 END) AS fifties " +
                "FROM batting_entry be " +
                "JOIN cricket_scorecard cs ON cs.id = be.scorecard_id " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " +
                commFilter +
                "GROUP BY LOWER(TRIM(be.player_name)) " +
                "HAVING TRIM(MAX(be.player_name)) <> '' " +
                "ORDER BY SUM(be.runs) DESC, COUNT(DISTINCT cs.match_id) DESC");
        if (targetCommunityId != null) batQ.setParameter("cid", targetCommunityId);
        batQ.setMaxResults(25);
        @SuppressWarnings("unchecked")
        List<Object[]> batRows = batQ.getResultList();

        List<CricketBatsmanMetric> topBatsmen = new ArrayList<>();
        Map<String, CricketBatsmanMetric> batByKey = new LinkedHashMap<>();
        int batRank = 1;
        for (Object[] r : batRows) {
            String pName = r[0] != null ? r[0].toString().trim() : "";
            if (pName.isEmpty()) continue;
            Long playerId = r[1] instanceof Number n ? n.longValue() : null;
            String team = r[2] != null ? r[2].toString().trim() : "—";
            int matches = toInt(r[3]);
            int innings = toInt(r[4]);
            int notOuts = toInt(r[5]);
            int runs = toInt(r[6]);
            int balls = toInt(r[7]);
            int fours = toInt(r[8]);
            int sixes = toInt(r[9]);
            int highScore = toInt(r[10]);
            int hundreds = toInt(r[11]);
            int fifties = toInt(r[12]);
            int dismissals = Math.max(0, innings - notOuts);
            double avg = dismissals > 0 ? Math.round((runs * 10.0) / dismissals) / 10.0 : (runs > 0 ? (double) runs : 0.0);
            double sr = balls > 0 ? Math.round((runs * 1000.0) / balls) / 10.0 : 0.0;
            CricketBatsmanMetric metric = new CricketBatsmanMetric(
                    batRank++, playerId, pName, team, matches, innings, notOuts, runs, balls,
                    fours, sixes, highScore, avg, sr, hundreds, fifties
            );
            topBatsmen.add(metric);
            batByKey.put(pName.toLowerCase(Locale.ROOT), metric);
        }

        // 2. SQL-aggregated bowling leaderboard (top 25)
        jakarta.persistence.Query bowlQ = em.createNativeQuery(
                "SELECT MAX(bw.player_name) AS player_name, MAX(bw.player_id) AS player_id, " +
                "COUNT(DISTINCT cs.match_id) AS matches, " +
                "COALESCE(SUM(bw.overs), 0) AS overs, " +
                "COALESCE(SUM(bw.maidens), 0) AS maidens, " +
                "COALESCE(SUM(bw.runs), 0) AS runs_conceded, " +
                "COALESCE(SUM(bw.wickets), 0) AS wickets, " +
                "MAX(bw.wickets) AS best_wkts " +
                "FROM bowling_entry bw " +
                "JOIN cricket_scorecard cs ON cs.id = bw.scorecard_id " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " +
                commFilter +
                "GROUP BY LOWER(TRIM(bw.player_name)) " +
                "HAVING TRIM(MAX(bw.player_name)) <> '' " +
                "ORDER BY SUM(bw.wickets) DESC, SUM(bw.runs) ASC");
        if (targetCommunityId != null) bowlQ.setParameter("cid", targetCommunityId);
        bowlQ.setMaxResults(25);
        @SuppressWarnings("unchecked")
        List<Object[]> bowlRows = bowlQ.getResultList();

        List<CricketBowlerMetric> topBowlers = new ArrayList<>();
        Map<String, CricketBowlerMetric> bowlByKey = new LinkedHashMap<>();
        int bowlRank = 1;
        for (Object[] r : bowlRows) {
            String pName = r[0] != null ? r[0].toString().trim() : "";
            if (pName.isEmpty()) continue;
            Long playerId = r[1] instanceof Number n ? n.longValue() : null;
            int matches = toInt(r[2]);
            double overs = r[3] instanceof Number n ? Math.round(n.doubleValue() * 10.0) / 10.0 : 0.0;
            int maidens = toInt(r[4]);
            int runsConceded = toInt(r[5]);
            int wickets = toInt(r[6]);
            int bestWkts = toInt(r[7]);
            int wholeOvers = (int) Math.floor(overs);
            int remBalls = (int) Math.round((overs - wholeOvers) * 10.0);
            int totalBalls = wholeOvers * 6 + remBalls;
            double avg = wickets > 0 ? Math.round((runsConceded * 10.0) / wickets) / 10.0 : 0.0;
            double economy = totalBalls > 0 ? Math.round((runsConceded * 60.0) / totalBalls) / 10.0 : 0.0;
            double sr = wickets > 0 && totalBalls > 0 ? Math.round((totalBalls * 10.0) / wickets) / 10.0 : 0.0;
            String key = pName.toLowerCase(Locale.ROOT);
            String team = batByKey.containsKey(key) ? batByKey.get(key).teamName() : "—";
            String bestFigures = bestWkts > 0 ? bestWkts + "W" : "-";
            CricketBowlerMetric metric = new CricketBowlerMetric(
                    bowlRank++, playerId, pName, team, matches, overs, maidens,
                    runsConceded, wickets, avg, economy, sr, bestFigures
            );
            topBowlers.add(metric);
            bowlByKey.put(key, metric);
        }

        // 3. MOM counts from cricket_scorecard
        String momFilter = targetCommunityId != null
                ? "WHERE stm.community_id = :cid AND cs.mom_player_name IS NOT NULL AND TRIM(cs.mom_player_name) <> '' "
                : "WHERE cs.mom_player_name IS NOT NULL AND TRIM(cs.mom_player_name) <> '' ";
        jakarta.persistence.Query momQ = em.createNativeQuery(
                "SELECT LOWER(TRIM(cs.mom_player_name)), COUNT(*) FROM cricket_scorecard cs " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " + momFilter +
                "GROUP BY LOWER(TRIM(cs.mom_player_name))");
        if (targetCommunityId != null) momQ.setParameter("cid", targetCommunityId);
        @SuppressWarnings("unchecked")
        List<Object[]> momRows = momQ.getResultList();
        Map<String, Integer> momByKey = new HashMap<>();
        for (Object[] r : momRows) {
            if (r[0] != null) momByKey.put(r[0].toString(), toInt(r[1]));
        }

        // 4. Unified Player Rankings & 0-100 Performance Indices
        Set<String> allPlayerKeys = new LinkedHashSet<>();
        allPlayerKeys.addAll(batByKey.keySet());
        allPlayerKeys.addAll(bowlByKey.keySet());

        int maxRuns = Math.max(1, topBatsmen.stream().mapToInt(CricketBatsmanMetric::runs).max().orElse(1));
        int maxWkts = Math.max(1, topBowlers.stream().mapToInt(CricketBowlerMetric::wickets).max().orElse(1));

        List<CricketPlayerRankingMetric> rankingsList = new ArrayList<>();
        List<CricketPerformanceMetric> perfList = new ArrayList<>();
        for (String key : allPlayerKeys) {
            CricketBatsmanMetric b = batByKey.get(key);
            CricketBowlerMetric bw = bowlByKey.get(key);
            String name = b != null ? b.playerName() : bw.playerName();
            Long pId = b != null && b.playerId() != null ? b.playerId() : (bw != null ? bw.playerId() : null);
            String team = b != null ? b.teamName() : bw.teamName();
            int matches = Math.max(b != null ? b.matches() : 0, bw != null ? bw.matches() : 0);
            int runs = b != null ? b.runs() : 0;
            int wkts = bw != null ? bw.wickets() : 0;
            int notOuts = b != null ? b.notOuts() : 0;
            int moms = momByKey.getOrDefault(key, 0);
            int points = runs + wkts * 20 + moms * 25 + notOuts * 5;
            rankingsList.add(new CricketPlayerRankingMetric(0, pId, name, team, points, matches, moms));

            int batIdx = b != null
                    ? (int) Math.min(100, Math.round((runs * 70.0 / maxRuns) + Math.min(30.0, b.strikeRate() / 6.0)))
                    : 0;
            int bowlIdx = bw != null
                    ? (int) Math.min(100, Math.round((wkts * 75.0 / maxWkts) + (bw.economy() > 0 ? Math.max(0.0, 25.0 - bw.economy() * 2.0) : 0.0)))
                    : 0;
            int allRoundIdx = (int) Math.round((batIdx + bowlIdx) / 2.0);
            perfList.add(new CricketPerformanceMetric(name, matches, batIdx, bowlIdx, allRoundIdx));
        }

        rankingsList.sort((a, b) -> Integer.compare(b.score(), a.score()));
        List<CricketPlayerRankingMetric> playerRankings = new ArrayList<>();
        for (int i = 0; i < Math.min(10, rankingsList.size()); i++) {
            CricketPlayerRankingMetric m = rankingsList.get(i);
            playerRankings.add(new CricketPlayerRankingMetric(
                    i + 1, m.playerId(), m.playerName(), m.teamName(), m.score(), m.matches(), m.momCount()
            ));
        }

        perfList.sort((a, b) -> Integer.compare(b.allRounderIdx(), a.allRounderIdx()));
        List<CricketPerformanceMetric> performanceIndices = perfList.stream().limit(8).toList();

        // 5. Recent match innings comparison (latest 8 scorecards)
        jakarta.persistence.Query recentQ = em.createNativeQuery(
                "SELECT stm.id, cs.result, cs.mom_player_name, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 1 THEN be.batting_team_name END), COALESCE(ta.team_name, stm.placeholder_team_a, 'Team A')) AS t1, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 1 THEN be.total_runs END), 0) AS t1_runs, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 1 THEN be.wickets END), 0) AS t1_wkts, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 1 THEN be.overs END), '0') AS t1_ov, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 2 THEN be.batting_team_name END), COALESCE(tb.team_name, stm.placeholder_team_b, 'Team B')) AS t2, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 2 THEN be.total_runs END), 0) AS t2_runs, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 2 THEN be.wickets END), 0) AS t2_wkts, " +
                "COALESCE(MAX(CASE WHEN be.innings_no = 2 THEN be.overs END), '0') AS t2_ov " +
                "FROM cricket_scorecard cs " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " +
                "LEFT JOIN batting_entry be ON be.scorecard_id = cs.id " +
                "LEFT JOIN sports_tournament_team ta ON ta.id = stm.team_a_id " +
                "LEFT JOIN sports_tournament_team tb ON tb.id = stm.team_b_id " +
                commFilter +
                "GROUP BY stm.id, cs.id, cs.result, cs.mom_player_name, ta.team_name, tb.team_name, stm.placeholder_team_a, stm.placeholder_team_b " +
                "ORDER BY stm.id DESC");
        if (targetCommunityId != null) recentQ.setParameter("cid", targetCommunityId);
        recentQ.setMaxResults(8);
        @SuppressWarnings("unchecked")
        List<Object[]> recentRows = recentQ.getResultList();
        List<CricketMatchSummaryMetric> recentMatches = recentRows.stream().map(r -> new CricketMatchSummaryMetric(
                ((Number) r[0]).longValue(),
                r[3] != null ? r[3].toString() : "Team A",
                toInt(r[4]),
                toInt(r[5]),
                r[6] != null ? r[6].toString() : "0",
                r[7] != null ? r[7].toString() : "Team B",
                toInt(r[8]),
                toInt(r[9]),
                r[10] != null ? r[10].toString() : "0",
                r[1] != null ? r[1].toString() : null,
                r[2] != null ? r[2].toString() : null
        )).toList();

        return new CricketAnalyticsSummary(
                totalScorecards,
                topBatsmen.stream().limit(10).toList(),
                topBowlers.stream().limit(10).toList(),
                playerRankings,
                performanceIndices,
                recentMatches
        );
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardDataPayload getDashboardData(AppUser user, Long requestedCommunityId) {
        boolean isSuperAdmin = user != null && user.hasRole(ROLE_SUPER_ADMIN);
        Long targetCommunityId = isSuperAdmin ? requestedCommunityId
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : requestedCommunityId);

        if (analyticsCacheService != null) {
            return analyticsCacheService.getDashboardData(targetCommunityId,
                    () -> computeDashboardDataFromDb(targetCommunityId));
        }
        return computeDashboardDataFromDb(targetCommunityId);
    }

    private DashboardDataPayload computeDashboardDataFromDb(Long cid) {
        if (em == null) {
            return new DashboardDataPayload(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }

        // 1. Custom projection: Tournaments (no nested events, sponsors, contacts)
        @SuppressWarnings("unchecked")
        List<Object[]> tRows = em.createQuery(
                "SELECT t.id, t.name, t.registrationStatus, t.maxParticipants, t.eventDateStart, t.eventDateEnd " +
                "FROM SportsTournament t " +
                "WHERE (:cid IS NULL OR t.community.id = :cid) " +
                "ORDER BY t.createdAt DESC")
                .setParameter("cid", cid)
                .getResultList();
        List<DashboardTournamentItem> tournaments = tRows.stream().map(r -> new DashboardTournamentItem(
                (Long) r[0],
                asStr(r[1]),
                asStr(r[2]),
                r[3] instanceof Number n ? n.intValue() : null,
                asStr(r[4]),
                asStr(r[5])
        )).toList();

        // 2. Custom projection: Event Formats batch + Events (no sponsors, contacts, descriptions)
        @SuppressWarnings("unchecked")
        List<Object[]> fmtRows = em.createQuery(
                "SELECT ef.event.id, ef.format FROM SportsEventFormat ef " +
                "WHERE (:cid IS NULL OR ef.event.community.id = :cid)")
                .setParameter("cid", cid)
                .getResultList();
        Map<Long, List<String>> formatsByEventId = new HashMap<>();
        for (Object[] r : fmtRows) {
            if (r[0] != null && r[1] != null) {
                formatsByEventId.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add(r[1].toString());
            }
        }

        @SuppressWarnings("unchecked")
        List<Object[]> eRows = em.createQuery(
                "SELECT e.id, e.name, e.eventDateStart, e.eventDateEnd, e.tournamentType, e.gender, " +
                "e.minAge, e.maxAge, e.maxParticipants, e.status, t.registrationStatus, e.auctionStatus, " +
                "s.name, t.id, v.name, v.city " +
                "FROM SportsEvent e " +
                "LEFT JOIN e.sport s LEFT JOIN e.tournament t LEFT JOIN e.venue v " +
                "WHERE (:cid IS NULL OR e.community.id = :cid) " +
                "ORDER BY e.eventDateStart DESC")
                .setParameter("cid", cid)
                .getResultList();
        List<DashboardEventItem> events = eRows.stream().map(r -> {
            Long id = (Long) r[0];
            String regStatus = r[9] != null ? r[9].toString() : asStr(r[10]);
            return new DashboardEventItem(
                    id,
                    asStr(r[1]),
                    asStr(r[2]),
                    asStr(r[3]),
                    formatsByEventId.getOrDefault(id, List.of()),
                    asStr(r[4]),
                    asStr(r[5]),
                    r[6] instanceof Number n ? n.intValue() : null,
                    r[7] instanceof Number n ? n.intValue() : null,
                    r[8] instanceof Number n ? n.intValue() : null,
                    regStatus,
                    asStr(r[11]),
                    asStr(r[12]),
                    (Long) r[13],
                    asStr(r[14]),
                    asStr(r[15])
            );
        }).toList();

        // 3. Custom projection: Active Event Registrations (with eventId always resolved)
        @SuppressWarnings("unchecked")
        List<Object[]> regRows = em.createQuery(
                "SELECT r.id, e.id, u.id, fm.id, r.playerName, u.fullName, fm.name, " +
                "fm.gender, u.gender, r.age, fm.age, c.name, r.flatNumber, r.relation, r.role, " +
                "r.status, r.registeredAt " +
                "FROM SportsEventRegistration r " +
                "LEFT JOIN r.event e LEFT JOIN r.user u LEFT JOIN r.familyMember fm LEFT JOIN r.category c " +
                "WHERE (:cid IS NULL OR r.community.id = :cid) " +
                "AND r.status IN :statuses")
                .setParameter("cid", cid)
                .setParameter("statuses", List.of(
                        SportsEventRegistration.RegistrationStatus.PENDING,
                        SportsEventRegistration.RegistrationStatus.REGISTERED,
                        SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .getResultList();
        List<DashboardRegistrationItem> registrations = regRows.stream().map(r -> {
            String participantName = firstNonBlank(asStr(r[4]), asStr(r[6]), asStr(r[5]));
            String gender = firstNonBlank(asStr(r[7]), asStr(r[8]));
            Integer age = r[9] instanceof Number n ? n.intValue() : (r[10] instanceof Number m ? m.intValue() : null);
            return new DashboardRegistrationItem(
                    (Long) r[0],
                    (Long) r[1],
                    (Long) r[2],
                    (Long) r[3],
                    participantName,
                    gender,
                    age,
                    asStr(r[11]),
                    asStr(r[12]),
                    asStr(r[13]),
                    asStr(r[14]),
                    asStr(r[15]),
                    asStr(r[16])
            );
        }).toList();

        // 4. Custom projection: Paid / Waived Tournament Payments (single community-wide query)
        @SuppressWarnings("unchecked")
        List<Object[]> payRows = em.createQuery(
                "SELECT p.id, t.id, t.name, p.playerKey, p.playerName, p.flatNumber, " +
                "p.paymentStatus, p.amount, p.paymentMode, p.transactionRef, p.paidAt, p.createdAt, p.markedByUserName " +
                "FROM SportsTournamentPlayerPayment p " +
                "JOIN p.tournament t " +
                "WHERE (:cid IS NULL OR t.community.id = :cid) " +
                "AND p.paymentStatus IN :pStatuses")
                .setParameter("cid", cid)
                .setParameter("pStatuses", List.of(
                        SportsTournamentPlayerPayment.PaymentStatus.PAID,
                        SportsTournamentPlayerPayment.PaymentStatus.WAIVED))
                .getResultList();
        List<DashboardPaymentItem> payments = payRows.stream().map(r -> new DashboardPaymentItem(
                (Long) r[0],
                (Long) r[1],
                asStr(r[2]),
                asStr(r[3]),
                asStr(r[4]),
                asStr(r[5]),
                asStr(r[6]),
                r[7] instanceof Number n ? n.doubleValue() : 0.0,
                asStr(r[8]),
                asStr(r[9]),
                firstNonBlank(asStr(r[10]), asStr(r[11])),
                asStr(r[12])
        )).toList();

        // 5. Custom projection: Schedule Configs & Matches (replaces N+1 config/match calls)
        @SuppressWarnings("unchecked")
        List<Object[]> cfgRows = em.createQuery(
                "SELECT c.id, e.id, c.tournamentName, s.name, e.name " +
                "FROM SportsTournamentConfig c " +
                "LEFT JOIN c.event e LEFT JOIN c.sport s " +
                "WHERE (:cid IS NULL OR c.community.id = :cid)")
                .setParameter("cid", cid)
                .getResultList();
        List<DashboardScheduleConfigItem> scheduleConfigs = cfgRows.stream().map(r -> new DashboardScheduleConfigItem(
                (Long) r[0],
                (Long) r[1],
                asStr(r[2]),
                asStr(r[3]),
                asStr(r[4])
        )).toList();

        @SuppressWarnings("unchecked")
        List<Object[]> mRows = em.createQuery(
                "SELECT m.id, c.id, m.round, m.status, m.scheduledAt, " +
                "ta.teamName, tb.teamName, m.placeholderTeamA, m.placeholderTeamB, " +
                "m.scoreTeamA, m.scoreTeamB, m.winnerName, w.teamName, m.winnerSide, v.name, " +
                "ta.id, tb.id, w.id " +
                "FROM SportsTournamentMatch m " +
                "JOIN m.config c " +
                "LEFT JOIN m.teamA ta LEFT JOIN m.teamB tb LEFT JOIN m.winner w LEFT JOIN m.venue v " +
                "WHERE (:cid IS NULL OR c.community.id = :cid)")
                .setParameter("cid", cid)
                .getResultList();
        List<DashboardMatchItem> matches = mRows.stream().map(r -> new DashboardMatchItem(
                (Long) r[0],
                (Long) r[1],
                r[2] != null ? r[2].toString().replace('_', ' ') : null,
                asStr(r[3]),
                asStr(r[4]),
                firstNonBlank(asStr(r[5]), asStr(r[7])),
                firstNonBlank(asStr(r[6]), asStr(r[8])),
                asStr(r[9]),
                asStr(r[10]),
                firstNonBlank(asStr(r[11]), asStr(r[12])),
                asStr(r[13]),
                asStr(r[14]),
                (Long) r[15],
                (Long) r[16],
                (Long) r[17]
        )).toList();

        // 6. Custom projection: Auction Teams & Assigned Players (replaces N+1 team/roster calls)
        @SuppressWarnings("unchecked")
        List<Object[]> pRows = em.createQuery(
                "SELECT p.assignedTeam.id, p.playerName FROM SportsAuctionPlayer p " +
                "WHERE p.assignedTeam IS NOT NULL AND (:cid IS NULL OR p.config.community.id = :cid)")
                .setParameter("cid", cid)
                .getResultList();
        Map<Long, List<String>> playersByTeamId = new HashMap<>();
        for (Object[] r : pRows) {
            if (r[0] != null && r[1] != null) {
                playersByTeamId.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add(r[1].toString());
            }
        }

        @SuppressWarnings("unchecked")
        List<Object[]> teamRows = em.createQuery(
                "SELECT t.id, cfg.id, cfg.seasonName, e.name, s.name, t.teamName, cap.fullName, own.fullName, t.ownerName " +
                "FROM SportsAuctionTeam t " +
                "JOIN t.config cfg LEFT JOIN cfg.event e LEFT JOIN cfg.sport s " +
                "LEFT JOIN t.captainUser cap LEFT JOIN t.ownerUser own " +
                "WHERE (:cid IS NULL OR cfg.community.id = :cid)")
                .setParameter("cid", cid)
                .getResultList();
        List<DashboardTeamItem> teams = teamRows.stream().map(r -> {
            Long id = (Long) r[0];
            String captain = firstNonBlank(asStr(r[6]), asStr(r[8]), asStr(r[7]));
            return new DashboardTeamItem(
                    id,
                    (Long) r[1],
                    asStr(r[2]),
                    asStr(r[3]),
                    asStr(r[4]),
                    asStr(r[5]),
                    captain,
                    playersByTeamId.getOrDefault(id, List.of())
            );
        }).toList();

        return new DashboardDataPayload(tournaments, events, registrations, payments, scheduleConfigs, matches, teams);
    }

    private static String asStr(Object val) {
        return val != null ? val.toString() : null;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }

    private static int toInt(Object val) {
        return val instanceof Number n ? n.intValue() : 0;
    }
}
