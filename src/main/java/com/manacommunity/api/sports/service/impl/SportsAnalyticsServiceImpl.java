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
        return getDashboardData(user, requestedCommunityId, true);
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardDataPayload getDashboardData(AppUser user, Long requestedCommunityId, boolean includeRegistrations) {
        boolean isSuperAdmin = user != null && user.hasRole(ROLE_SUPER_ADMIN);
        Long targetCommunityId = isSuperAdmin ? requestedCommunityId
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : requestedCommunityId);

        DashboardDataPayload payload;
        if (analyticsCacheService != null) {
            payload = analyticsCacheService.getDashboardData(targetCommunityId,
                    () -> computeDashboardDataFromDb(targetCommunityId));
        } else {
            payload = computeDashboardDataFromDb(targetCommunityId);
        }
        if (includeRegistrations) {
            return payload;
        }
        // The cache always stores the full snapshot, so trimming here keeps the cache
        // key stable and avoids a second expensive projection per mode.
        return new DashboardDataPayload(payload.tournaments(), payload.events(), List.of(),
                payload.payments(), payload.scheduleConfigs(), payload.matches(), payload.teams(),
                payload.stages(), payload.partnerRequestCounts());
    }

    private DashboardDataPayload computeDashboardDataFromDb(Long cid) {
        if (em == null) {
            return new DashboardDataPayload(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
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
                "s.name, t.id, v.name, v.city, e.minPlayers, e.maxPlayers, e.requiredTeams " +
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
                    asStr(r[15]),
                    r[16] instanceof Number n ? n.intValue() : null,
                    r[17] instanceof Number n ? n.intValue() : null,
                    r[18] instanceof Number n ? n.intValue() : null
            );
        }).toList();

        // 3. Custom projection: Active Event Registrations (with eventId always resolved)
        @SuppressWarnings("unchecked")
        List<Object[]> regRows = em.createQuery(
                "SELECT r.id, e.id, u.id, fm.id, r.playerName, u.fullName, fm.name, " +
                "fm.gender, u.gender, r.age, fm.age, c.name, r.flatNumber, r.relation, r.role, " +
                "r.status, r.registeredAt, r.verifiedAt, r.lookingForPartner, r.partnerConfirmationStatus " +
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
                    asStr(r[16]),
                    asStr(r[17]),
                    r[18] instanceof Boolean b ? b : null,
                    asStr(r[19])
            );
        }).toList();

        // 3b. Partner-pool request counts grouped by event, so the dashboard can
        // render partner matching without a second per-filter REST round trip.
        @SuppressWarnings("unchecked")
        List<Object[]> partnerRequestRows = em.createQuery(
                "SELECT pr.event.id, pr.status, COUNT(pr) FROM SportsPartnerRequest pr " +
                "WHERE pr.event IS NOT NULL AND (:cid IS NULL OR pr.event.community.id = :cid) " +
                "GROUP BY pr.event.id, pr.status")
                .setParameter("cid", cid)
                .getResultList();
        Map<Long, long[]> partnerRequestBuckets = new HashMap<>();
        for (Object[] row : partnerRequestRows) {
            if (!(row[0] instanceof Number eventId)) continue;
            long[] bucket = partnerRequestBuckets.computeIfAbsent(eventId.longValue(), key -> new long[5]);
            long count = row[2] instanceof Number n ? n.longValue() : 0L;
            String status = asStr(row[1]);
            if ("REQUESTED".equalsIgnoreCase(status)) bucket[0] += count;
            else if ("ACCEPTED".equalsIgnoreCase(status)) bucket[1] += count;
            else if ("DECLINED".equalsIgnoreCase(status)) bucket[2] += count;
            else if ("CANCELLED".equalsIgnoreCase(status)) bucket[3] += count;
            else if ("EXPIRED".equalsIgnoreCase(status)) bucket[4] += count;
        }
        List<DashboardPartnerRequestCountItem> partnerRequestCounts = partnerRequestBuckets.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new DashboardPartnerRequestCountItem(
                        entry.getKey(),
                        (int) entry.getValue()[0],
                        (int) entry.getValue()[1],
                        (int) entry.getValue()[2],
                        (int) entry.getValue()[3],
                        (int) entry.getValue()[4]))
                .toList();

        // 4. Custom projection: Paid / Waived Tournament Payments (single community-wide query)
        @SuppressWarnings("unchecked")
        List<Object[]> payRows = em.createQuery(
                "SELECT p.id, t.id, t.name, p.playerKey, p.playerName, p.flatNumber, " +
                "p.paymentStatus, p.amount, p.paymentMode, p.transactionRef, p.paidAt, p.createdAt, p.markedByUserName, " +
                "u.id, fm.id " +
                "FROM SportsTournamentPlayerPayment p " +
                "LEFT JOIN p.user u LEFT JOIN p.familyMember fm " +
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
                asStr(r[12]),
                r[13] instanceof Number n ? n.longValue() : null,
                r[14] instanceof Number n ? n.longValue() : null
        )).toList();

        // 5. Custom projection: Schedule Configs & Matches (replaces N+1 config/match calls)
        @SuppressWarnings("unchecked")
        List<Object[]> reserveRows = em.createQuery(
                "SELECT rd.config.id, rd.status FROM SportsTournamentReserveDay rd " +
                "WHERE (:cid IS NULL OR rd.config.community.id = :cid)")
                .setParameter("cid", cid)
                .getResultList();
        Map<Long, int[]> reserveByConfig = new HashMap<>();
        for (Object[] r : reserveRows) {
            if (!(r[0] instanceof Number n)) continue;
            long configId = n.longValue();
            int[] counts = reserveByConfig.computeIfAbsent(configId, k -> new int[2]);
            counts[0] += 1;
            String status = asStr(r[1]);
            if ("USED".equalsIgnoreCase(status) || "ACTIVATED".equalsIgnoreCase(status)) counts[1] += 1;
        }

        @SuppressWarnings("unchecked")
        List<Object[]> cfgRows = em.createQuery(
                "SELECT c.id, e.id, c.tournamentName, s.name, e.name, " +
                "c.startDate, c.endDate, c.matchDurationMinutes, c.breakBetweenMatchesMinutes " +
                "FROM SportsTournamentConfig c " +
                "LEFT JOIN c.event e LEFT JOIN c.sport s " +
                "WHERE (:cid IS NULL OR c.community.id = :cid)")
                .setParameter("cid", cid)
                .getResultList();
        List<DashboardScheduleConfigItem> scheduleConfigs = cfgRows.stream().map(r -> {
            Long configId = (Long) r[0];
            int[] reserveCounts = reserveByConfig.getOrDefault(configId, new int[2]);
            return new DashboardScheduleConfigItem(
                    configId,
                    (Long) r[1],
                    asStr(r[2]),
                    asStr(r[3]),
                    asStr(r[4]),
                    asStr(r[5]),
                    asStr(r[6]),
                    r[7] instanceof Number n ? n.intValue() : null,
                    r[8] instanceof Number n ? n.intValue() : null,
                    reserveCounts[0],
                    reserveCounts[1]
            );
        }).toList();

        @SuppressWarnings("unchecked")
        List<Object[]> stageRows = em.createQuery(
                "SELECT st.id, c.id, e.id, st.stageName, st.stageType, st.stageOrder, " +
                "st.stageStatus, st.publicationStatus, st.startDate, st.endDate " +
                "FROM SportsTournamentStage st " +
                "JOIN st.config c LEFT JOIN c.event e " +
                "WHERE (:cid IS NULL OR c.community.id = :cid) " +
                "ORDER BY c.id, st.stageOrder")
                .setParameter("cid", cid)
                .getResultList();
        List<DashboardStageItem> stages = stageRows.stream().map(r -> new DashboardStageItem(
                (Long) r[0],
                (Long) r[1],
                r[2] instanceof Number n ? n.longValue() : null,
                asStr(r[3]),
                asStr(r[4]),
                r[5] instanceof Number n ? n.intValue() : null,
                asStr(r[6]),
                asStr(r[7]),
                asStr(r[8]),
                asStr(r[9])
        )).toList();

        @SuppressWarnings("unchecked")
        List<Object[]> mRows = em.createQuery(
                "SELECT m.id, c.id, m.round, m.status, m.scheduledAt, " +
                "ta.teamName, tb.teamName, m.placeholderTeamA, m.placeholderTeamB, " +
                "m.scoreTeamA, m.scoreTeamB, m.winnerName, w.teamName, m.winnerSide, v.name, " +
                "ta.id, tb.id, w.id, m.umpires, m.reserveDayMatch, m.durationMinutes, v.id, " +
                "m.stageId, g.groupName, m.startedAt, m.completedAt " +
                "FROM SportsTournamentMatch m " +
                "JOIN m.config c " +
                "LEFT JOIN m.teamA ta LEFT JOIN m.teamB tb LEFT JOIN m.winner w LEFT JOIN m.venue v " +
                "LEFT JOIN m.group g " +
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
                (Long) r[17],
                asStr(r[18]),
                r[19] instanceof Boolean b && b,
                r[20] instanceof Number n ? n.intValue() : null,
                r[21] instanceof Number n ? n.longValue() : null,
                r[22] instanceof Number n ? n.longValue() : null,
                asStr(r[23]),
                asStr(r[24]),
                asStr(r[25])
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

        return new DashboardDataPayload(tournaments, events, registrations, payments, scheduleConfigs, matches, teams, stages, partnerRequestCounts);
    }

    // ---- Tournament Progress & Event Tracking ----

    @Override
    @Transactional(readOnly = true)
    public TournamentOverviewPayload getTournamentOverview(AppUser user, Long requestedCommunityId, String sport) {
        DashboardDataPayload data = getDashboardData(user, requestedCommunityId);
        List<DashboardEventItem> events = filterEventsBySport(data.events(), sport);
        List<TournamentEventProgress> details = events.stream().map(e -> buildEventProgress(data, e)).toList();
        List<TournamentProgressEventSummary> summaries = details.stream().map(d -> new TournamentProgressEventSummary(
                d.eventId(), d.eventName(), d.sport(), d.tournament(), d.tournamentId(),
                d.status(), d.statusLabel(), d.currentStageKey(), d.currentStageLabel(), d.firstMatchAt(),
                d.totalMatches(), d.completedMatches(), d.liveMatches(), d.upcomingMatches(), d.progressPercent(),
                d.registeredCount(), d.confirmedCount(), d.pendingCount()
        )).toList();

        int notStarted = (int) details.stream().filter(d -> "NOT_STARTED".equals(statusGroupForBackend(d.status()))).count();
        int inProgress = (int) details.stream().filter(d -> "IN_PROGRESS".equals(d.status())).count();
        int live = (int) details.stream().filter(d -> d.liveMatches() > 0).count();
        int completed = (int) details.stream().filter(d -> "COMPLETED".equals(d.status())).count();
        int awaiting = (int) details.stream().filter(d -> "AWAITING_UPDATE".equals(statusGroupForBackend(d.status()))).count();
        int cancelled = (int) details.stream().filter(d -> "CANCELLED".equals(d.status())).count();
        int onHold = (int) details.stream().filter(d -> "ON_HOLD".equals(d.status())).count();
        int activeStageEvents = (int) details.stream().filter(d ->
                "IN_PROGRESS".equals(d.status())
                        || List.of("GROUP_STAGE", "ROUND_OF_16", "QUARTER_FINAL", "SEMI_FINAL", "FINAL").contains(d.currentStageKey())
        ).count();

        List<String> stageKeys = List.of("GROUP_STAGE", "ROUND_OF_16", "QUARTER_FINAL", "SEMI_FINAL", "FINAL");
        List<StageProgressCount> stageProgress = stageKeys.stream().map(key -> new StageProgressCount(
                key, stageLabel(key), (int) details.stream().filter(d -> key.equals(d.currentStageKey())).count()
        )).toList();
        List<StageProgressCount> activeStages = stageProgress.stream().filter(s -> s.count() > 0).toList();
        String summary = activeStages.isEmpty()
                ? "Group / Quarter / Semi / Final"
                : String.join(" · ", activeStages.stream().map(s -> s.label() + " " + s.count()).toList());

        return new TournamentOverviewPayload(
                details.size(), notStarted, inProgress, live, completed, awaiting, cancelled, onHold,
                activeStageEvents, summary, stageProgress, summaries
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<StageDistributionItem> getStageDistribution(AppUser user, Long requestedCommunityId, String sport) {
        DashboardDataPayload data = getDashboardData(user, requestedCommunityId);
        List<DashboardEventItem> events = filterEventsBySport(data.events(), sport);
        List<TournamentEventProgress> details = events.stream().map(e -> buildEventProgress(data, e)).toList();
        List<String[]> descriptors = List.of(
                new String[]{"NOT_STARTED", "Not Started"},
                new String[]{"GROUP_STAGE", "Group Stage"},
                new String[]{"ROUND_OF_16", "Round of 16"},
                new String[]{"QUARTER_FINAL", "Quarter-finals"},
                new String[]{"SEMI_FINAL", "Semi-finals"},
                new String[]{"FINAL", "Final"},
                new String[]{"COMPLETED", "Completed"},
                new String[]{"STAGE_UNAVAILABLE", "Stage unavailable"}
        );
        int total = details.size();
        List<StageDistributionItem> distribution = new ArrayList<>();
        for (String[] descriptor : descriptors) {
            List<Long> ids = details.stream()
                    .filter(d -> descriptor[0].equals(distributionKeyForBackend(d)))
                    .map(TournamentEventProgress::eventId)
                    .toList();
            double percentage = total > 0 ? Math.round(ids.size() * 1000.0 / total) / 10.0 : 0.0;
            distribution.add(new StageDistributionItem(descriptor[0], descriptor[1], ids.size(), percentage, ids));
        }
        return distribution;
    }

    @Override
    @Transactional(readOnly = true)
    public TournamentEventProgress getEventTournamentProgress(AppUser user, Long requestedCommunityId, Long eventId) {
        DashboardDataPayload data = getDashboardData(user, requestedCommunityId);
        DashboardEventItem event = data.events().stream()
                .filter(e -> eventId != null && eventId.equals(e.id()))
                .findFirst()
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Sports event not found: " + eventId));
        return buildEventProgress(data, event);
    }

    private List<DashboardEventItem> filterEventsBySport(List<DashboardEventItem> events, String sport) {
        if (sport == null || sport.isBlank() || "ALL".equalsIgnoreCase(sport)) return events;
        return events.stream().filter(e -> e.sportName() != null && e.sportName().equalsIgnoreCase(sport.trim())).toList();
    }

    private String statusGroupForBackend(String status) {
        if (status == null) return "AWAITING_UPDATE";
        return switch (status) {
            case "COMPLETED", "CANCELLED", "UNKNOWN", "IN_PROGRESS", "ON_HOLD" -> status;
            default -> "NOT_STARTED";
        };
    }

    private String distributionKeyForBackend(TournamentEventProgress detail) {
        if ("COMPLETED".equals(detail.status())) return "COMPLETED";
        String group = statusGroupForBackend(detail.status());
        if (!"IN_PROGRESS".equals(group)) return "NOT_STARTED";
        String stage = detail.currentStageKey();
        if (stage == null) return "STAGE_UNAVAILABLE";
        return switch (stage) {
            case "GROUP_STAGE" -> "GROUP_STAGE";
            case "ROUND_OF_16" -> "ROUND_OF_16";
            case "QUARTER_FINAL" -> "QUARTER_FINAL";
            case "SEMI_FINAL", "THIRD_PLACE" -> "SEMI_FINAL";
            case "FINAL" -> "FINAL";
            default -> "STAGE_UNAVAILABLE";
        };
    }

    private static String normalizeCodeUpper(String raw) {
        if (raw == null) return "";
        return raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replaceAll("\\s+", "_");
    }

    private static String lifecycleStatusFromRaw(String raw) {
        String normalized = normalizeCodeUpper(raw);
        if (normalized.isEmpty()) return "UNKNOWN";
        return switch (normalized) {
            case "DRAFT" -> "DRAFT";
            case "REGISTRATION_OPEN", "OPEN" -> "REGISTRATION_OPEN";
            case "REGISTRATION_CLOSED", "CLOSED" -> "REGISTRATION_CLOSED";
            case "READY_TO_START", "READY" -> "READY_TO_START";
            case "LIVE", "IN_PROGRESS" -> "IN_PROGRESS";
            case "COMPLETED", "FINISHED" -> "COMPLETED";
            case "CANCELLED", "CANCELED" -> "CANCELLED";
            case "ON_HOLD", "HOLD" -> "ON_HOLD";
            default -> "UNKNOWN";
        };
    }

    private static String lifecycleStatusLabel(String status) {
        return switch (status) {
            case "DRAFT" -> "Draft";
            case "REGISTRATION_OPEN" -> "Registration open";
            case "REGISTRATION_CLOSED" -> "Registration closed";
            case "READY_TO_START" -> "Ready to start";
            case "IN_PROGRESS" -> "In progress";
            case "COMPLETED" -> "Completed";
            case "CANCELLED" -> "Cancelled";
            case "ON_HOLD" -> "On hold";
            default -> "Awaiting update";
        };
    }

    private static String normalizeStageKey(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace('-', ' ').replace('_', ' ').replaceAll("\\s+", " ");
        if (value.isEmpty()) return "OTHER";
        if (value.contains("QUARTER")) return "QUARTER_FINAL";
        if (value.contains("SEMI") && !value.contains("QUARTER")) return "SEMI_FINAL";
        if (value.contains("THIRD") || value.contains("3RD")) return "THIRD_PLACE";
        if (value.contains("ROUND OF 16") || value.contains("PRE QUARTER") || value.contains("ROUND 16")) return "ROUND_OF_16";
        if (value.contains("ROUND OF 32")) return "ROUND_OF_32";
        if (value.contains("ROUND OF 64")) return "ROUND_OF_64";
        if (value.contains("SUPER FINAL")) return "FINAL";
        if (value.contains("FINAL")) return "FINAL";
        if (value.contains("GROUP") || value.contains("LEAGUE") || value.contains("SWISS") || value.contains("ELIMINATOR") || value.contains("QUALIFIER")) return "GROUP_STAGE";
        if (value.contains("COMPLETED")) return "COMPLETED";
        if (value.contains("REGISTRATION")) return "REGISTRATION";
        return "OTHER";
    }

    private static String stageLabel(String key) {
        return switch (key) {
            case "REGISTRATION" -> "Registration";
            case "GROUP_STAGE" -> "Group Stage";
            case "ROUND_OF_64" -> "Round of 64";
            case "ROUND_OF_32" -> "Round of 32";
            case "ROUND_OF_16" -> "Round of 16";
            case "QUARTER_FINAL" -> "Quarter-finals";
            case "SEMI_FINAL" -> "Semi-finals";
            case "THIRD_PLACE" -> "Third-place playoff";
            case "FINAL" -> "Final";
            case "COMPLETED" -> "Completed";
            default -> "Other stage";
        };
    }

    private static int stageOrderForKey(String key) {
        return switch (key) {
            case "REGISTRATION" -> 0;
            case "GROUP_STAGE" -> 10;
            case "ROUND_OF_64" -> 20;
            case "ROUND_OF_32" -> 30;
            case "ROUND_OF_16" -> 40;
            case "QUARTER_FINAL" -> 50;
            case "SEMI_FINAL" -> 60;
            case "THIRD_PLACE" -> 65;
            case "FINAL" -> 70;
            case "COMPLETED" -> 90;
            default -> 80;
        };
    }

    private static String normalizeMatchStatus(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replaceAll("\\s+", "_");
    }

    private static boolean isMatchCompleted(DashboardMatchItem m) {
        String status = normalizeMatchStatus(m.status());
        if (m.completedAt() != null && !m.completedAt().isBlank()) return true;
        return Set.of("COMPLETED", "FINISHED", "RESULT_RECORDED", "WALKOVER", "FORFEITED").contains(status);
    }

    private static boolean isMatchLive(DashboardMatchItem m) {
        String status = normalizeMatchStatus(m.status());
        return Set.of("LIVE", "IN_PROGRESS", "RESUMED", "SUSPENDED").contains(status);
    }

    private static boolean isMatchDraft(DashboardMatchItem m) {
        return "DRAFT".equals(normalizeMatchStatus(m.status()));
    }

    private static boolean isMatchCancelled(DashboardMatchItem m) {
        return Set.of("CANCELLED", "CANCELED", "BYE", "AUTO_ADVANCED").contains(normalizeMatchStatus(m.status()));
    }

    private static String matchScore(DashboardMatchItem m) {
        if (m.scoreTeamA() == null && m.scoreTeamB() == null) return null;
        return (m.scoreTeamA() != null ? m.scoreTeamA() : "—") + " – " + (m.scoreTeamB() != null ? m.scoreTeamB() : "—");
    }

    private static Integer parseScoreInteger(String value) {
        if (value == null) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private TournamentEventProgress buildEventProgress(DashboardDataPayload data, DashboardEventItem event) {
        Long eventId = event.id();
        List<DashboardScheduleConfigItem> configs = data.scheduleConfigs().stream()
                .filter(c -> eventId != null && eventId.equals(c.eventId()))
                .toList();
        Set<Long> configIds = new LinkedHashSet<>();
        for (DashboardScheduleConfigItem c : configs) if (c.id() != null) configIds.add(c.id());
        Map<Long, DashboardStageItem> stagesById = new LinkedHashMap<>();
        for (DashboardStageItem st : data.stages()) {
            if (st.id() == null) continue;
            boolean eventMatch = eventId != null && eventId.equals(st.eventId());
            boolean configMatch = st.configId() != null && configIds.contains(st.configId());
            if (eventMatch || configMatch) stagesById.put(st.id(), st);
        }
        List<DashboardStageItem> configuredStages = stagesById.values().stream()
                .sorted(Comparator.comparing(st -> st.stageOrder() != null ? st.stageOrder() : 0))
                .toList();
        List<DashboardMatchItem> matches = data.matches().stream()
                .filter(m -> m.configId() != null && configIds.contains(m.configId()))
                .toList();
        List<DashboardRegistrationItem> regs = data.registrations().stream()
                .filter(r -> r.eventId() != null && r.eventId().equals(eventId))
                .toList();
        List<DashboardTeamItem> teamItems = data.teams().stream()
                .filter(t -> t.configId() != null && configIds.contains(t.configId()))
                .toList();

        List<EventProgressFixture> fixtures = new ArrayList<>();
        List<EventProgressFixture> results = new ArrayList<>();
        int completedMatches = 0, liveMatches = 0, upcomingMatches = 0, totalMatches = 0;
        String firstMatchAt = null, lastMatchAt = null;
        for (DashboardMatchItem m : matches) {
            boolean completed = isMatchCompleted(m);
            boolean live = !completed && isMatchLive(m);
            boolean cancelled = isMatchCancelled(m);
            boolean draft = !completed && !live && isMatchDraft(m);
            String status = m.status();
            String stageName = null;
            if (m.stageId() != null && stagesById.containsKey(m.stageId())) {
                stageName = stagesById.get(m.stageId()).stageName();
            }
            if (stageName == null || stageName.isBlank()) stageName = m.stage();
            boolean finalMatch = normalizeStageKey(m.stage()).equals("FINAL")
                    || (m.stageId() != null && stagesById.containsKey(m.stageId())
                    && normalizeStageKey(stagesById.get(m.stageId()).stageType()).equals("FINAL"));
            EventProgressFixture fixture = new EventProgressFixture(
                    m.id(), m.configId(), stageName, status, m.scheduledAt(), m.startedAt(), m.completedAt(),
                    m.homeTeam(), m.awayTeam(), matchScore(m), m.winnerName(), m.venueName(), m.groupName(),
                    finalMatch, completed
            );
            fixtures.add(fixture);
            if (completed) results.add(fixture);
            if (completed || live || cancelled) {
                if (completed) completedMatches++;
                if (live) liveMatches++;
            } else {
                if (!draft) upcomingMatches++;
            }
            if (!cancelled) {
                totalMatches++;
                String candidate = m.scheduledAt() != null && !m.scheduledAt().isBlank() ? m.scheduledAt()
                        : (m.startedAt() != null ? m.startedAt() : m.completedAt());
                if (candidate != null && !candidate.isBlank()) {
                    if (firstMatchAt == null || candidate.compareTo(firstMatchAt) < 0) firstMatchAt = candidate;
                    if (lastMatchAt == null || candidate.compareTo(lastMatchAt) > 0) lastMatchAt = candidate;
                }
            }
        }
        results.sort((a, b) -> {
            String left = a.completedAt() != null ? a.completedAt() : (a.scheduledAt() != null ? a.scheduledAt() : "");
            String right = b.completedAt() != null ? b.completedAt() : (b.scheduledAt() != null ? b.scheduledAt() : "");
            return right.compareTo(left);
        });

        // Build stage rows from configured stages, falling back to stages derived from fixtures.
        List<EventProgressStage> stages = new ArrayList<>();
        Map<String, List<DashboardMatchItem>> matchesByStageKey = new LinkedHashMap<>();
        for (DashboardMatchItem m : matches) {
            String stageKey = m.stageId() != null && stagesById.containsKey(m.stageId())
                    ? normalizeStageKey(stagesById.get(m.stageId()).stageType())
                    : normalizeStageKey(m.stage());
            matchesByStageKey.computeIfAbsent(stageKey, k -> new ArrayList<>()).add(m);
        }
        if (!configuredStages.isEmpty()) {
            for (DashboardStageItem st : configuredStages) {
                String key = normalizeStageKey(st.stageType());
                List<DashboardMatchItem> stageMatches = matchesByStageKey.getOrDefault(key, List.of());
                stages.add(buildStageRow(st, key, stageMatches));
            }
        } else if (!matchesByStageKey.isEmpty()) {
            Long fallbackConfigId = configs.isEmpty() ? null : configs.get(0).id();
            for (Map.Entry<String, List<DashboardMatchItem>> entry : matchesByStageKey.entrySet()) {
                stages.add(buildDerivedStageRow(entry.getKey(), fallbackConfigId, entry.getValue()));
            }
            stages.sort(Comparator.comparing(EventProgressStage::stageOrder));
        }

        boolean hasFinalCompleted = results.stream().anyMatch(EventProgressFixture::finalMatch);
        boolean allCompetitiveComplete = !matches.isEmpty() && matches.stream()
                .filter(m -> !isMatchCancelled(m))
                .allMatch(SportsAnalyticsServiceImpl::isMatchCompleted);
        boolean configuredStagesComplete = !stages.isEmpty() && stages.stream().allMatch(s -> "COMPLETED".equals(s.state()));
        boolean inferredCompleted = allCompetitiveComplete && hasFinalCompleted && (stages.isEmpty() || configuredStagesComplete);
        String rawStatus = lifecycleStatusFromRaw(event.registrationStatus());
        String status;
        if ("CANCELLED".equals(rawStatus)) status = "CANCELLED";
        else if ("ON_HOLD".equals(rawStatus)) status = "ON_HOLD";
        else if ("COMPLETED".equals(rawStatus) || inferredCompleted) status = "COMPLETED";
        else if (completedMatches > 0 || liveMatches > 0 || "IN_PROGRESS".equals(rawStatus)) status = "IN_PROGRESS";
        else if ("READY_TO_START".equals(rawStatus)) status = "READY_TO_START";
        else if ("REGISTRATION_CLOSED".equals(rawStatus)) status = "REGISTRATION_CLOSED";
        else if ("REGISTRATION_OPEN".equals(rawStatus)) status = "REGISTRATION_OPEN";
        else if ("DRAFT".equals(rawStatus)) status = "DRAFT";
        else if (!matches.isEmpty() || !stages.isEmpty()) status = "READY_TO_START";
        else status = "UNKNOWN";

        String statusGroup = statusGroupForBackend(status);
        String currentStageKey;
        if ("COMPLETED".equals(status)) currentStageKey = "COMPLETED";
        else if ("CANCELLED".equals(status) || "UNKNOWN".equals(status)) currentStageKey = null;
        else if ("NOT_STARTED".equals(statusGroup) && !"ON_HOLD".equals(status)) currentStageKey = "REGISTRATION";
        else if (!stages.isEmpty()) {
            EventProgressStage liveStage = stages.stream().filter(s -> s.liveMatches() > 0).findFirst().orElse(null);
            if (liveStage != null) currentStageKey = stageKeyFromName(liveStage.stageType());
            else {
                EventProgressStage next = stages.stream().filter(s -> !"COMPLETED".equals(s.state())).findFirst().orElse(null);
                EventProgressStage last = stages.get(stages.size() - 1);
                currentStageKey = stageKeyFromName(next != null ? next.stageType() : last.stageType());
            }
        } else if (liveMatches > 0 || completedMatches > 0) {
            DashboardMatchItem activeMatch = matches.stream()
                    .filter(m -> isMatchLive(m) || (!isMatchCompleted(m) && !isMatchDraft(m) && !isMatchCancelled(m)))
                    .findFirst().orElse(matches.isEmpty() ? null : matches.get(0));
            currentStageKey = activeMatch != null ? normalizeStageKey(activeMatch.stage()) : null;
        } else {
            currentStageKey = null;
        }
        String currentStageLabel = currentStageKey != null ? stageLabel(currentStageKey) : "-";
        int progressPercent = totalMatches > 0
                ? (int) Math.round(completedMatches * 100.0 / totalMatches)
                : ("COMPLETED".equals(status) ? 100 : 0);

        int confirmed = (int) regs.stream().filter(r -> "CONFIRMED".equalsIgnoreCase(r.status()) || "REGISTERED".equalsIgnoreCase(r.status())).count();
        int pending = (int) regs.stream().filter(r -> "PENDING".equalsIgnoreCase(r.status())).count();

        List<EventProgressTeam> teams = new ArrayList<>();
        for (DashboardTeamItem t : teamItems) {
            List<String> players = t.players() == null ? List.of() : t.players();
            teams.add(new EventProgressTeam(t.id(), t.configId(), t.teamName(), t.captainName(), players, players.size()));
        }

        String champion = null, runnerUp = null;
        EventProgressFixture finalResult = results.stream().filter(EventProgressFixture::finalMatch).findFirst().orElse(null);
        if (finalResult != null) {
            champion = finalResult.winner();
            if (champion != null && champion.equals(finalResult.homeTeam())) runnerUp = finalResult.awayTeam();
            else if (champion != null && champion.equals(finalResult.awayTeam())) runnerUp = finalResult.homeTeam();
            if (champion == null) {
                Integer a = parseScoreInteger(extractScoreSide(finalResult.score(), true));
                Integer b = parseScoreInteger(extractScoreSide(finalResult.score(), false));
                if (a != null && b != null && !a.equals(b)) {
                    champion = a > b ? finalResult.homeTeam() : finalResult.awayTeam();
                    runnerUp = a > b ? finalResult.awayTeam() : finalResult.homeTeam();
                }
            }
        }

        List<EventProgressStandingGroup> standings = buildStandings(results);
        List<EventProgressTimelineItem> timeline = buildEventTimeline(eventId, event, status, currentStageKey, stages, regs, fixtures, results, finalResult, champion, runnerUp, firstMatchAt);

        return new TournamentEventProgress(
                eventId, event.name(), event.sportName(),
                event.tournamentId() != null ? String.valueOf(event.tournamentId()) : null,
                event.tournamentId(), status, lifecycleStatusLabel(status), currentStageKey, currentStageLabel,
                firstMatchAt, regs.size(), confirmed, pending, totalMatches, completedMatches, liveMatches,
                upcomingMatches, progressPercent, champion, runnerUp, stages, fixtures, results, teams, standings, timeline
        );
    }

    private String stageKeyFromName(String raw) {
        return normalizeStageKey(raw);
    }

    private static String extractScoreSide(String score, boolean home) {
        if (score == null) return null;
        String[] parts = score.split("[–-]");
        if (parts.length < 2) return null;
        return home ? parts[0].trim() : parts[1].trim();
    }

    private EventProgressStage buildStageRow(DashboardStageItem st, String key, List<DashboardMatchItem> stageMatches) {
        int total = 0, completed = 0, live = 0, upcoming = 0;
        for (DashboardMatchItem m : stageMatches) {
            if (isMatchCancelled(m)) continue;
            total++;
            if (isMatchCompleted(m)) completed++;
            else if (isMatchLive(m)) live++;
            else if (!isMatchDraft(m)) upcoming++;
        }
        String state;
        if (total > 0 && completed == total) state = "COMPLETED";
        else if (completed > 0 || live > 0) state = "IN_PROGRESS";
        else if ("COMPLETED".equalsIgnoreCase(st.stageStatus())) state = "COMPLETED";
        else state = "NOT_STARTED";
        int percent = total > 0 ? (int) Math.round(completed * 100.0 / total) : 0;
        return new EventProgressStage(
                st.id(), st.configId(), st.stageName(), st.stageType(), st.stageOrder(),
                st.stageStatus(), st.publicationStatus(), st.startDate(), st.endDate(),
                total, completed, live, upcoming, percent, state
        );
    }

    private EventProgressStage buildDerivedStageRow(String key, Long configId, List<DashboardMatchItem> stageMatches) {
        int total = 0, completed = 0, live = 0, upcoming = 0;
        for (DashboardMatchItem m : stageMatches) {
            if (isMatchCancelled(m)) continue;
            total++;
            if (isMatchCompleted(m)) completed++;
            else if (isMatchLive(m)) live++;
            else if (!isMatchDraft(m)) upcoming++;
        }
        String state = total > 0 && completed == total ? "COMPLETED" : (completed > 0 || live > 0 ? "IN_PROGRESS" : "NOT_STARTED");
        int percent = total > 0 ? (int) Math.round(completed * 100.0 / total) : 0;
        return new EventProgressStage(
                null, configId, stageLabel(key), key, stageOrderForKey(key), null, null, null, null,
                total, completed, live, upcoming, percent, state
        );
    }

    private List<EventProgressStandingGroup> buildStandings(List<EventProgressFixture> results) {
        Map<String, Map<String, int[]>> byGroup = new LinkedHashMap<>();
        Map<String, Map<String, List<String>>> formByGroup = new LinkedHashMap<>();
        for (EventProgressFixture match : results) {
            String group = match.groupName() != null && !match.groupName().isBlank() ? match.groupName() : "Overall";
            String home = match.homeTeam(), away = match.awayTeam();
            if (home == null && away == null) continue;
            Map<String, int[]> table = byGroup.computeIfAbsent(group, k -> new LinkedHashMap<>());
            Map<String, List<String>> form = formByGroup.computeIfAbsent(group, k -> new LinkedHashMap<>());
            if (home != null && !home.isBlank()) {
                table.computeIfAbsent(home, k -> new int[5]);
                form.computeIfAbsent(home, k -> new ArrayList<>());
            }
            if (away != null && !away.isBlank()) {
                table.computeIfAbsent(away, k -> new int[5]);
                form.computeIfAbsent(away, k -> new ArrayList<>());
            }
            if (home == null || away == null || home.isBlank() || away.isBlank() || home.equals(away)) continue;
            int[] hRow = table.get(home), aRow = table.get(away);
            hRow[0]++; aRow[0]++;
            Integer ha = parseScoreInteger(extractScoreSide(match.score(), true));
            Integer aw = parseScoreInteger(extractScoreSide(match.score(), false));
            String outcome;
            if (ha != null && aw != null && !ha.equals(aw)) outcome = ha > aw ? "HOME" : "AWAY";
            else if (match.winner() != null && match.winner().equals(home)) outcome = "HOME";
            else if (match.winner() != null && match.winner().equals(away)) outcome = "AWAY";
            else outcome = "DRAW";
            if ("DRAW".equals(outcome)) {
                hRow[3]++; aRow[3]++; hRow[4]++; aRow[4]++;
                form.get(home).add("D"); form.get(away).add("D");
            } else if ("HOME".equals(outcome)) {
                hRow[1]++; aRow[2]++; hRow[4] += 3;
                form.get(home).add("W"); form.get(away).add("L");
            } else {
                aRow[1]++; hRow[2]++; aRow[4] += 3;
                form.get(away).add("W"); form.get(home).add("L");
            }
        }
        List<EventProgressStandingGroup> groups = new ArrayList<>();
        for (Map.Entry<String, Map<String, int[]>> entry : byGroup.entrySet()) {
            Map<String, int[]> table = entry.getValue();
            List<String> names = new ArrayList<>(table.keySet());
            names.sort((a, b) -> {
                int[] left = table.get(a), right = table.get(b);
                if (left[4] != right[4]) return Integer.compare(right[4], left[4]);
                if (left[1] != right[1]) return Integer.compare(right[1], left[1]);
                return a.compareToIgnoreCase(b);
            });
            List<EventProgressStandingRow> rows = new ArrayList<>();
            int rank = 1;
            for (String name : names) {
                int[] stats = table.get(name);
                int played = stats[0];
                List<String> form = formByGroup.getOrDefault(entry.getKey(), Map.of()).getOrDefault(name, List.of());
                List<String> recentForm = form.size() > 5 ? form.subList(form.size() - 5, form.size()) : form;
                rows.add(new EventProgressStandingRow(
                        rank++, name, played, stats[1], stats[2], stats[3], stats[4],
                        played > 0 ? Math.round(stats[1] * 1000.0 / played) / 1000.0 : 0.0,
                        new ArrayList<>(recentForm)
                ));
            }
            groups.add(new EventProgressStandingGroup(entry.getKey(), rows));
        }
        return groups;
    }

    private List<EventProgressTimelineItem> buildEventTimeline(
            Long eventId, DashboardEventItem event, String status, String currentStageKey,
            List<EventProgressStage> stages, List<DashboardRegistrationItem> regs,
            List<EventProgressFixture> fixtures, List<EventProgressFixture> results,
            EventProgressFixture finalResult, String champion, String runnerUp, String firstMatchAt
    ) {
        List<EventProgressTimelineItem> timeline = new ArrayList<>();
        if (!regs.isEmpty()) {
            String earliest = regs.stream().map(DashboardRegistrationItem::registeredAt)
                    .filter(s -> s != null && !s.isBlank()).min(String::compareTo).orElse(null);
            timeline.add(new EventProgressTimelineItem(
                    eventId + "-registration", "Registration activity",
                    regs.size() + " registration" + (regs.size() == 1 ? "" : "s") + " recorded",
                    earliest, "COMPLETE"
            ));
        } else if ("REGISTRATION_OPEN".equals(status)) {
            timeline.add(new EventProgressTimelineItem(
                    eventId + "-registration-open", "Registration opened",
                    "Registration is open", null, "CURRENT"
            ));
        }
        if (!stages.isEmpty()) {
            for (EventProgressStage stage : stages) {
                String timestamp = stage.startDate() != null && !stage.startDate().isBlank() ? stage.startDate() : null;
                if (timestamp == null) {
                    timestamp = fixtures.stream()
                            .filter(f -> normalizeStageKey(f.stage()).equals(normalizeStageKey(stage.stageType())))
                            .map(f -> f.scheduledAt() != null ? f.scheduledAt() : f.completedAt())
                            .filter(s -> s != null && !s.isBlank())
                            .min(String::compareTo).orElse(null);
                }
                String state = "COMPLETED".equals(stage.state()) ? "COMPLETE" : ("IN_PROGRESS".equals(stage.state()) ? "CURRENT" : "PENDING");
                timeline.add(new EventProgressTimelineItem(
                        eventId + "-stage-" + stage.stageOrder(), stage.stageName() + " stage",
                        stage.completedMatches() + "/" + stage.totalMatches() + " matches completed",
                        timestamp, state
                ));
            }
        } else if (firstMatchAt != null) {
            timeline.add(new EventProgressTimelineItem(
                    eventId + "-first-match", "First match scheduled",
                    results.isEmpty() ? "Awaiting first verified result" : "First match recorded",
                    firstMatchAt, results.isEmpty() ? "CURRENT" : "COMPLETE"
            ));
        }
        if (finalResult != null) {
            timeline.add(new EventProgressTimelineItem(
                    eventId + "-final", champion != null ? "Winner declared" : "Final completed",
                    champion != null
                            ? champion + (runnerUp != null ? " defeated " + runnerUp : " won the final")
                            : "Final result recorded",
                    finalResult.completedAt() != null ? finalResult.completedAt() : finalResult.scheduledAt(),
                    "COMPLETE"
            ));
        } else if ("COMPLETED".equals(status)) {
            timeline.add(new EventProgressTimelineItem(
                    eventId + "-completed", "Tournament completed",
                    "All recorded tournament stages and results are complete",
                    fixtures.stream().map(f -> f.completedAt() != null ? f.completedAt() : f.scheduledAt())
                            .filter(s -> s != null && !s.isBlank()).max(String::compareTo).orElse(null),
                    "COMPLETE"
            ));
        }
        if (timeline.isEmpty()) {
            timeline.add(new EventProgressTimelineItem(
                    eventId + "-status", "Tournament status",
                    "Awaiting tournament schedule and match records", null,
                    "UNKNOWN".equals(status) ? "PENDING" : "CURRENT"
            ));
        }
        timeline.sort(Comparator.comparing((EventProgressTimelineItem t) -> t.timestamp() != null ? t.timestamp() : "9999"));
        return timeline;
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

    // ---- Phase 2: summary aggregates & server-side pagination ----

    private static final String SUMMARY_SCOPE_JOINS =
            " LEFT JOIN r.event e LEFT JOIN e.sport s LEFT JOIN e.tournament t";

    private static final String SUMMARY_SCOPE_FILTER =
            " AND (:sportParam IS NULL OR LOWER(s.name) = :sportParam)" +
            " AND (:tournamentParam IS NULL OR t.id = :tournamentParam)" +
            " AND (:fromParam IS NULL OR e.eventDateStart >= :fromParam)" +
            " AND (:toParam IS NULL OR e.eventDateStart <= :toParam)";

    @Override
    @Transactional(readOnly = true)
    public AnalyticsSummaryPayload getAnalyticsSummary(AppUser user, Long requestedCommunityId, String sport,
                                                       Long tournamentId, Integer year, String timeRange) {
        Long targetCommunityId = resolveCommunityId(user, requestedCommunityId);
        if (analyticsCacheService != null) {
            return analyticsCacheService.getSummary(targetCommunityId, sport, tournamentId, year, timeRange,
                    () -> computeAnalyticsSummaryFromDb(targetCommunityId, sport, tournamentId, year, timeRange));
        }
        return computeAnalyticsSummaryFromDb(targetCommunityId, sport, tournamentId, year, timeRange);
    }

    @Override
    @Transactional(readOnly = true)
    public RegistrationPage getRegistrationPage(AppUser user, Long requestedCommunityId, RegistrationPageQuery query) {
        Long targetCommunityId = resolveCommunityId(user, requestedCommunityId);
        return queryRegistrationPage(targetCommunityId, query);
    }

    private Long resolveCommunityId(AppUser user, Long requestedCommunityId) {
        boolean isSuperAdmin = user != null && user.hasRole(ROLE_SUPER_ADMIN);
        return isSuperAdmin ? requestedCommunityId
                : (user != null && user.getCommunity() != null ? user.getCommunity().getId() : requestedCommunityId);
    }

    private record EventSummaryScope(
            Long id,
            String name,
            String eventDateStart,
            String status,
            Long sportId,
            String sportName,
            String sportIcon,
            Long tournamentId
    ) {}

    private record TournamentSummaryScope(
            Long id,
            String name,
            String status,
            String startDate,
            String endDate
    ) {}

    private AnalyticsSummaryPayload computeAnalyticsSummaryFromDb(Long cid, String sport, Long tournamentId,
                                                                  Integer year, String timeRange) {
        if (em == null) {
            return emptySummaryPayload();
        }
        String sportParam = sport == null || sport.isBlank() || "ALL".equalsIgnoreCase(sport)
                ? null : sport.trim().toLowerCase(Locale.ROOT);
        LocalDate[] window = resolveDateWindow(year, timeRange);
        LocalDate from = window[0];
        LocalDate to = window[1];

        @SuppressWarnings("unchecked")
        List<Object[]> tournamentRows = em.createQuery(
                        "SELECT t.id, t.name, t.registrationStatus, t.eventDateStart, t.eventDateEnd " +
                        "FROM SportsTournament t " +
                        "WHERE (:cid IS NULL OR t.community.id = :cid) " +
                        "ORDER BY t.createdAt DESC")
                .setParameter("cid", cid)
                .getResultList();
        List<TournamentSummaryScope> tournaments = tournamentRows.stream()
                .map(r -> new TournamentSummaryScope(
                        (Long) r[0], asStr(r[1]), asStr(r[2]), asStr(r[3]), asStr(r[4])))
                .toList();

        @SuppressWarnings("unchecked")
        List<Object[]> eventRows = em.createQuery(
                        "SELECT e.id, e.name, e.eventDateStart, e.status, s.id, s.name, s.icon, t.id " +
                        "FROM SportsEvent e LEFT JOIN e.sport s LEFT JOIN e.tournament t " +
                        "WHERE (:cid IS NULL OR e.community.id = :cid)" + SUMMARY_SCOPE_FILTER)
                .setParameter("cid", cid)
                .setParameter("sportParam", sportParam)
                .setParameter("tournamentParam", tournamentId)
                .setParameter("fromParam", from)
                .setParameter("toParam", to)
                .getResultList();
        List<EventSummaryScope> events = eventRows.stream()
                .map(r -> new EventSummaryScope(
                        (Long) r[0],
                        asStr(r[1]),
                        asStr(r[2]),
                        asStr(r[3]),
                        r[4] instanceof Number n ? n.longValue() : null,
                        asStr(r[5]),
                        asStr(r[6]),
                        r[7] instanceof Number n ? n.longValue() : null))
                .toList();

        List<Long> scopedEventIds = events.stream().map(EventSummaryScope::id).filter(Objects::nonNull).toList();
        List<SportsEventRegistration.RegistrationStatus> activeStatuses = List.of(
                SportsEventRegistration.RegistrationStatus.PENDING,
                SportsEventRegistration.RegistrationStatus.REGISTERED,
                SportsEventRegistration.RegistrationStatus.CONFIRMED);

        RegistrationAggregates aggregates = scopedEventIds.isEmpty()
                ? emptyAggregates()
                : loadRegistrationAggregates(cid, sportParam, tournamentId, from, to, activeStatuses,
                events, tournaments);

        return new AnalyticsSummaryPayload(aggregates, events.size(), tournaments.size(), java.time.Instant.now().toString());
    }

    /** Empty aggregates that still expose the four fixed age buckets for stable chart shapes. */
    private static RegistrationAggregates emptyAggregates() {
        return new RegistrationAggregates(0, 0, 0, 0, List.of(), List.of(),
                List.of(new DemographicCount("0-12", 0), new DemographicCount("13-18", 0),
                        new DemographicCount("19-44", 0), new DemographicCount("45+", 0)),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private AnalyticsSummaryPayload emptySummaryPayload() {
        return new AnalyticsSummaryPayload(
                emptyAggregates(),
                0, 0, java.time.Instant.now().toString());
    }

    /** Resolves the inclusive event-date window implied by a year and/or a rolling range. */
    private static LocalDate[] resolveDateWindow(Integer year, String timeRange) {
        LocalDate today = LocalDate.now();
        LocalDate from = null;
        LocalDate to = null;
        if (year != null) {
            from = LocalDate.of(year, 1, 1);
            to = LocalDate.of(year, 12, 31);
        }
        if (timeRange != null && !timeRange.isBlank() && !"ALL".equalsIgnoreCase(timeRange)) {
            if ("THIS_YEAR".equalsIgnoreCase(timeRange)) {
                LocalDate rangeStart = LocalDate.of(today.getYear(), 1, 1);
                LocalDate rangeEnd = LocalDate.of(today.getYear(), 12, 31);
                from = from == null || rangeStart.isAfter(from) ? rangeStart : from;
                to = to == null || rangeEnd.isBefore(to) ? rangeEnd : to;
            } else if ("LAST_30_DAYS".equalsIgnoreCase(timeRange)) {
                LocalDate rangeStart = today.minusDays(30);
                from = from == null || rangeStart.isAfter(from) ? rangeStart : from;
                to = to == null || today.isBefore(to) ? today : to;
            }
        }
        return new LocalDate[]{from, to};
    }

    private RegistrationAggregates loadRegistrationAggregates(
            Long cid,
            String sportParam,
            Long tournamentId,
            LocalDate from,
            LocalDate to,
            List<SportsEventRegistration.RegistrationStatus> activeStatuses,
            List<EventSummaryScope> events,
            List<TournamentSummaryScope> tournaments) {

        Map<Long, int[]> eventCounts = new HashMap<>();
        Map<Long, int[]> tournamentCounts = new HashMap<>();
        Map<String, Integer> statusTotals = new LinkedHashMap<>();
        long totalRegistrations = 0;
        long confirmedRegistrations = 0;
        long pendingRegistrations = 0;

        @SuppressWarnings("unchecked")
        List<Object[]> eventStatusRows = applySummaryScope(em.createQuery(
                        "SELECT e.id, r.status, COUNT(r)" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " GROUP BY e.id, r.status"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getResultList();
        for (Object[] row : eventStatusRows) {
            if (!(row[0] instanceof Number eventId)) continue;
            int count = toInt(row[2]);
            int[] bucket = eventCounts.computeIfAbsent(eventId.longValue(), key -> new int[3]);
            String status = asStr(row[1]);
            bucket[0] += count;
            if ("CONFIRMED".equalsIgnoreCase(status)) bucket[1] += count;
            else bucket[2] += count;
            statusTotals.merge(status == null ? "UNKNOWN" : status.toUpperCase(Locale.ROOT), count, Integer::sum);
            totalRegistrations += count;
            if ("CONFIRMED".equalsIgnoreCase(status)) confirmedRegistrations += count;
            else pendingRegistrations += count;
        }

        @SuppressWarnings("unchecked")
        List<Object[]> tournamentStatusRows = applySummaryScope(em.createQuery(
                        "SELECT t.id, r.status, COUNT(r)" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " AND t IS NOT NULL GROUP BY t.id, r.status"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getResultList();
        for (Object[] row : tournamentStatusRows) {
            if (!(row[0] instanceof Number tid)) continue;
            int count = toInt(row[2]);
            int[] bucket = tournamentCounts.computeIfAbsent(tid.longValue(), key -> new int[3]);
            bucket[0] += count;
            if ("CONFIRMED".equalsIgnoreCase(asStr(row[1]))) bucket[1] += count;
            else bucket[2] += count;
        }

        @SuppressWarnings("unchecked")
        List<Object[]> userRows = applySummaryScope(em.createQuery(
                        "SELECT t.id, COUNT(DISTINCT COALESCE(fm.id, u.id, r.id))" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " LEFT JOIN r.user u LEFT JOIN r.familyMember fm" +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " AND t IS NOT NULL GROUP BY t.id"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getResultList();
        Map<Long, Integer> usersByTournament = new HashMap<>();
        for (Object[] row : userRows) {
            if (row[0] instanceof Number tid) usersByTournament.put(tid.longValue(), toInt(row[1]));
        }

        long uniqueParticipants = 0;
        Object uniqueResult = applySummaryScope(em.createQuery(
                        "SELECT COUNT(DISTINCT COALESCE(fm.id, u.id, r.id))" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " LEFT JOIN r.user u LEFT JOIN r.familyMember fm" +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getSingleResult();
        if (uniqueResult instanceof Number n) uniqueParticipants = n.longValue();

        Map<String, Integer> genderCounts = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> genderRows = applySummaryScope(em.createQuery(
                        "SELECT fm.gender, u.gender, COUNT(r)" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " LEFT JOIN r.user u LEFT JOIN r.familyMember fm" +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " GROUP BY fm.gender, u.gender"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getResultList();
        for (Object[] row : genderRows) {
            String gender = firstNonBlank(asStr(row[0]), asStr(row[1]));
            if (gender == null) continue;
            genderCounts.merge(gender.toUpperCase(Locale.ROOT), toInt(row[2]), Integer::sum);
        }

        int[] ageBuckets = new int[4];
        @SuppressWarnings("unchecked")
        List<Object[]> ageRows = applySummaryScope(em.createQuery(
                        "SELECT r.age, fm.age, COUNT(r)" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " LEFT JOIN r.familyMember fm" +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " GROUP BY r.age, fm.age"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getResultList();
        for (Object[] row : ageRows) {
            Integer age = row[0] instanceof Number n ? n.intValue() : (row[1] instanceof Number m ? m.intValue() : null);
            if (age == null || age < 0) continue;
            ageBuckets[age <= 12 ? 0 : age <= 18 ? 1 : age < 45 ? 2 : 3] += toInt(row[2]);
        }

        Map<String, Integer> flatCounts = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> flatRows = applySummaryScope(em.createQuery(
                        "SELECT r.flatNumber, COUNT(r)" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " AND r.flatNumber IS NOT NULL AND r.flatNumber <> ''" +
                        " GROUP BY r.flatNumber ORDER BY COUNT(r) DESC"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .setMaxResults(50)
                .getResultList();
        for (Object[] row : flatRows) {
            String flat = asStr(row[0]);
            if (flat == null) continue;
            flatCounts.merge(flat.trim(), toInt(row[1]), Integer::sum);
        }

        // Partner matching buckets per event, mirroring the frontend classifier so team
        // formation analytics survive the compact snapshot (registrations omitted).
        Map<Long, int[]> partnerBuckets = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> partnerRows = applySummaryScope(em.createQuery(
                        "SELECT e.id, r.partnerConfirmationStatus, r.lookingForPartner, COUNT(r)" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " AND (r.partnerConfirmationStatus IS NOT NULL OR r.lookingForPartner = true)" +
                        " GROUP BY e.id, r.partnerConfirmationStatus, r.lookingForPartner"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getResultList();
        for (Object[] row : partnerRows) {
            if (!(row[0] instanceof Number eventId)) continue;
            int count = toInt(row[3]);
            int[] bucket = partnerBuckets.computeIfAbsent(eventId.longValue(), key -> new int[4]);
            String partnerStatus = asStr(row[1]);
            if ("CONFIRMED".equalsIgnoreCase(partnerStatus) || "ACCEPTED".equalsIgnoreCase(partnerStatus)) {
                bucket[0] += count;
            } else if ("PENDING".equalsIgnoreCase(partnerStatus)) {
                bucket[1] += count;
            } else if ("DECLINED".equalsIgnoreCase(partnerStatus) || "REJECTED".equalsIgnoreCase(partnerStatus)) {
                bucket[3] += count;
            } else if (Boolean.TRUE.equals(row[2])) {
                bucket[2] += count;
            }
        }
        List<EventPartnerSummary> partnerByEvent = partnerBuckets.entrySet().stream()
                .map(entry -> new EventPartnerSummary(entry.getKey(), entry.getValue()[0],
                        entry.getValue()[1], entry.getValue()[2], entry.getValue()[3]))
                .toList();

        Map<Long, int[]> eventCountBySport = new HashMap<>();
        Map<Long, String[]> sportMeta = new LinkedHashMap<>();
        for (EventSummaryScope event : events) {
            if (event.sportId() == null) continue;
            eventCountBySport.computeIfAbsent(event.sportId(), key -> new int[1])[0] += 1;
            sportMeta.putIfAbsent(event.sportId(), new String[]{
                    event.sportName() == null ? "Sport #" + event.sportId() : event.sportName(),
                    event.sportIcon()});
        }

        Map<Long, int[]> sportRegCounts = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> sportRows = applySummaryScope(em.createQuery(
                        "SELECT s.id, s.name, s.icon, COUNT(r)," +
                        " SUM(CASE WHEN r.status = :confirmedStatus THEN 1 ELSE 0 END)" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER + " AND s IS NOT NULL" +
                        " GROUP BY s.id, s.name, s.icon"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .setParameter("confirmedStatus", SportsEventRegistration.RegistrationStatus.CONFIRMED)
                .getResultList();
        for (Object[] row : sportRows) {
            if (!(row[0] instanceof Number sportId)) continue;
            long id = sportId.longValue();
            sportMeta.putIfAbsent(id, new String[]{asStr(row[1]), asStr(row[2])});
            sportRegCounts.put(id, new int[]{toInt(row[3]), toInt(row[4])});
        }
        Set<Long> sportIds = new LinkedHashSet<>();
        sportIds.addAll(sportMeta.keySet());
        sportIds.addAll(sportRegCounts.keySet());
        List<SportRegistrationSummary> sports = sportIds.stream()
                .map(id -> {
                    String[] meta = sportMeta.getOrDefault(id, new String[]{"Sport #" + id, null});
                    int[] counts = sportRegCounts.getOrDefault(id, new int[2]);
                    return new SportRegistrationSummary(id, meta[0],
                            meta[1], eventCountBySport.getOrDefault(id, new int[1])[0], counts[0], counts[1]);
                })
                .sorted(Comparator.comparingInt(SportRegistrationSummary::registrations).reversed()
                        .thenComparing(SportRegistrationSummary::sportName, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();

        Map<Long, Set<String>> tournamentSports = new LinkedHashMap<>();
        for (EventSummaryScope event : events) {
            if (event.tournamentId() == null || event.sportName() == null) continue;
            tournamentSports.computeIfAbsent(event.tournamentId(), key -> new LinkedHashSet<>()).add(event.sportName());
        }
        Map<Long, Integer> eventCountByTournament = new HashMap<>();
        for (EventSummaryScope event : events) {
            if (event.tournamentId() == null) continue;
            eventCountByTournament.merge(event.tournamentId(), 1, Integer::sum);
        }
        boolean hasScope = sportParam != null || tournamentId != null || from != null || to != null;
        List<TournamentRegistrationSummary> tournamentSummaries = tournaments.stream()
                .filter(t -> !hasScope || eventCountByTournament.containsKey(t.id())
                        || (tournamentId != null && tournamentId.equals(t.id())))
                .map(t -> {
                    int[] counts = tournamentCounts.getOrDefault(t.id(), new int[3]);
                    return new TournamentRegistrationSummary(
                            t.id(), t.name(), t.status(), t.startDate(), t.endDate(),
                            eventCountByTournament.getOrDefault(t.id(), 0),
                            counts[0], counts[1], counts[2],
                            usersByTournament.getOrDefault(t.id(), 0),
                            tournamentSports.getOrDefault(t.id(), Set.of()).stream().sorted().toList());
                })
                .toList();

        List<EventRegistrationSummary> eventSummaries = events.stream()
                .map(event -> {
                    int[] counts = eventCounts.getOrDefault(event.id(), new int[3]);
                    return new EventRegistrationSummary(
                            event.id(), event.name(), event.tournamentId(), event.sportName(), event.status(),
                            counts[0], counts[1], counts[2]);
                })
                .toList();

        TreeMap<String, int[]> trend = new TreeMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> trendRows = applySummaryScope(em.createQuery(
                        "SELECT EXTRACT(YEAR FROM r.registeredAt), EXTRACT(MONTH FROM r.registeredAt), COUNT(r)," +
                        " COUNT(DISTINCT COALESCE(fm.id, u.id, r.id))" +
                        " FROM SportsEventRegistration r" + SUMMARY_SCOPE_JOINS +
                        " LEFT JOIN r.user u LEFT JOIN r.familyMember fm" +
                        " WHERE (:cid IS NULL OR r.community.id = :cid)" +
                        " AND r.status IN :statuses" + SUMMARY_SCOPE_FILTER +
                        " AND r.registeredAt IS NOT NULL" +
                        " GROUP BY EXTRACT(YEAR FROM r.registeredAt), EXTRACT(MONTH FROM r.registeredAt)"),
                cid, sportParam, tournamentId, from, to)
                .setParameter("statuses", activeStatuses)
                .getResultList();
        for (Object[] row : trendRows) {
            if (!(row[0] instanceof Number y) || !(row[1] instanceof Number m)) continue;
            String key = String.format(Locale.ROOT, "%04d-%02d", y.intValue(), m.intValue());
            int[] bucket = trend.computeIfAbsent(key, k -> new int[2]);
            bucket[0] += toInt(row[2]);
            bucket[1] += toInt(row[3]);
        }
        List<RegistrationTrendPoint> monthlyTrend = trend.entrySet().stream()
                .map(entry -> new RegistrationTrendPoint(entry.getKey(), entry.getValue()[0], entry.getValue()[1]))
                .toList();

        long registrationsTotal = totalRegistrations;
        List<RegistrationStatusMetric> statusCounts = statusTotals.entrySet().stream()
                .map(entry -> new RegistrationStatusMetric(entry.getKey(), entry.getValue(),
                        registrationsTotal > 0 ? Math.round(entry.getValue() * 1000.0 / registrationsTotal) / 10.0 : 0.0))
                .toList();

        List<DemographicCount> genders = genderCounts.entrySet().stream()
                .map(entry -> new DemographicCount(entry.getKey(), entry.getValue()))
                .toList();
        List<DemographicCount> ageGroups = List.of(
                new DemographicCount("0-12", ageBuckets[0]),
                new DemographicCount("13-18", ageBuckets[1]),
                new DemographicCount("19-44", ageBuckets[2]),
                new DemographicCount("45+", ageBuckets[3]));
        List<DemographicCount> flats = flatCounts.entrySet().stream()
                .map(entry -> new DemographicCount(entry.getKey(), entry.getValue()))
                .toList();

        return new RegistrationAggregates(
                totalRegistrations,
                confirmedRegistrations,
                pendingRegistrations,
                uniqueParticipants,
                statusCounts,
                genders,
                ageGroups,
                flats,
                sports,
                tournamentSummaries,
                eventSummaries,
                monthlyTrend,
                partnerByEvent);
    }

    private jakarta.persistence.Query applySummaryScope(jakarta.persistence.Query query, Long cid, String sportParam,
                                                        Long tournamentId, LocalDate from, LocalDate to) {
        return query.setParameter("cid", cid)
                .setParameter("sportParam", sportParam)
                .setParameter("tournamentParam", tournamentId)
                .setParameter("fromParam", from)
                .setParameter("toParam", to);
    }

    private RegistrationPage queryRegistrationPage(Long cid, RegistrationPageQuery query) {
        int page = Math.max(query == null ? 1 : query.page(), 1);
        int size = Math.min(Math.max(query == null ? 25 : query.size(), 1), 200);
        if (em == null) {
            return new RegistrationPage(List.of(), PageMeta.of(page, size, 0));
        }
        StringBuilder fromWhere = new StringBuilder(
                " FROM SportsEventRegistration r" +
                " LEFT JOIN r.event e LEFT JOIN r.user u LEFT JOIN r.familyMember fm" +
                " LEFT JOIN r.category c LEFT JOIN e.sport s LEFT JOIN e.tournament t" +
                " WHERE (:cid IS NULL OR r.community.id = :cid)");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("cid", cid);
        if (query.eventId() != null) {
            fromWhere.append(" AND e.id = :eventId");
            params.put("eventId", query.eventId());
        }
        if (query.tournamentId() != null) {
            fromWhere.append(" AND t.id = :tournamentId");
            params.put("tournamentId", query.tournamentId());
        }
        String sport = query.sport();
        if (sport != null && !sport.isBlank() && !"ALL".equalsIgnoreCase(sport)) {
            fromWhere.append(" AND LOWER(s.name) = :sportParam");
            params.put("sportParam", sport.trim().toLowerCase(Locale.ROOT));
        }
        List<String> statuses = query.statuses();
        if (statuses != null && !statuses.isEmpty()) {
            fromWhere.append(" AND r.status IN :statuses");
            params.put("statuses", statuses.stream()
                    .map(value -> SportsEventRegistration.RegistrationStatus.valueOf(value))
                    .toList());
        }
        LocalDate[] window = resolveDateWindow(query.year(), query.timeRange());
        if (window[0] != null) {
            fromWhere.append(" AND e.eventDateStart >= :fromDate");
            params.put("fromDate", window[0]);
        }
        if (window[1] != null) {
            fromWhere.append(" AND e.eventDateStart <= :toDate");
            params.put("toDate", window[1]);
        }
        String search = query.search();
        if (search != null && !search.isBlank()) {
            fromWhere.append(" AND (LOWER(COALESCE(r.playerName, '')) LIKE :search" +
                    " OR LOWER(COALESCE(u.fullName, '')) LIKE :search" +
                    " OR LOWER(COALESCE(fm.name, '')) LIKE :search" +
                    " OR LOWER(COALESCE(e.name, '')) LIKE :search)");
            params.put("search", "%" + search.trim().toLowerCase(Locale.ROOT) + "%");
        }

        jakarta.persistence.Query countQuery = em.createQuery("SELECT COUNT(r)" + fromWhere);
        params.forEach(countQuery::setParameter);
        Object countResult = countQuery.getSingleResult();
        long total = countResult instanceof Number n ? n.longValue() : 0L;

        jakarta.persistence.Query pageQuery = em.createQuery(
                        "SELECT r.id, e.id, e.name, s.name, t.id, t.name, u.id, fm.id," +
                        " r.playerName, u.fullName, fm.name, fm.gender, u.gender, r.age, fm.age," +
                        " c.name, r.flatNumber, r.relation, r.role, r.status, r.registeredAt," +
                        " r.verifiedAt, r.lookingForPartner, r.partnerConfirmationStatus" +
                        fromWhere + registrationOrderClause(query.sortBy(), query.sortDirection()))
                .setFirstResult((page - 1) * size)
                .setMaxResults(size);
        params.forEach(pageQuery::setParameter);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = pageQuery.getResultList();
        List<RegistrationPageRow> content = rows.stream().map(r -> {
            String participantName = firstNonBlank(asStr(r[8]), asStr(r[10]), asStr(r[9]));
            String gender = firstNonBlank(asStr(r[11]), asStr(r[12]));
            Integer age = r[13] instanceof Number n ? n.intValue() : (r[14] instanceof Number m ? m.intValue() : null);
            return new RegistrationPageRow(
                    (Long) r[0],
                    (Long) r[1],
                    asStr(r[2]),
                    asStr(r[3]),
                    (Long) r[4],
                    asStr(r[5]),
                    (Long) r[6],
                    (Long) r[7],
                    participantName,
                    gender,
                    age,
                    asStr(r[15]),
                    asStr(r[16]),
                    asStr(r[17]),
                    asStr(r[18]),
                    asStr(r[19]),
                    asStr(r[20]),
                    asStr(r[21]),
                    r[22] instanceof Boolean b ? b : null,
                    asStr(r[23]));
        }).toList();

        return new RegistrationPage(content, PageMeta.of(page, size, total));
    }

    private static String registrationOrderClause(String sortBy, String sortDirection) {
        String direction = "asc".equalsIgnoreCase(sortDirection) ? "ASC" : "DESC";
        return switch (sortBy == null ? "" : sortBy) {
            case "name" -> " ORDER BY LOWER(COALESCE(r.playerName, fm.name, u.fullName)) " + direction + ", r.id DESC";
            case "event" -> " ORDER BY LOWER(COALESCE(e.name, '')) " + direction + ", r.id DESC";
            case "status" -> " ORDER BY r.status " + direction + ", r.id DESC";
            default -> " ORDER BY r.registeredAt " + direction + ", r.id DESC";
        };
    }
}
