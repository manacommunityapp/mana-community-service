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

        if (em == null) {
            return new CricketAnalyticsSummary(0, List.of(), List.of());
        }

        String commFilter = targetCommunityId != null ? "WHERE stm.community_id = :cid " : "";

        jakarta.persistence.Query countQ = em.createNativeQuery(
                "SELECT COUNT(DISTINCT cs.id) FROM cricket_scorecard cs " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " + commFilter);
        if (targetCommunityId != null) countQ.setParameter("cid", targetCommunityId);
        long totalScorecards = ((Number) countQ.getSingleResult()).longValue();

        jakarta.persistence.Query batQ = em.createNativeQuery(
                "SELECT cs.match_id, be.player_name, COALESCE(be.batting_team_name, '') AS team_name, be.runs, be.balls " +
                "FROM batting_entry be " +
                "JOIN cricket_scorecard cs ON cs.id = be.scorecard_id " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " + commFilter);
        if (targetCommunityId != null) batQ.setParameter("cid", targetCommunityId);
        @SuppressWarnings("unchecked")
        List<Object[]> batRows = batQ.getResultList();

        Map<String, List<Object[]>> batByPlayer = new LinkedHashMap<>();
        Map<String, String> batDisplayName = new LinkedHashMap<>();
        Map<String, String> batTeamName = new LinkedHashMap<>();
        for (Object[] r : batRows) {
            String pName = r[1] != null ? r[1].toString().trim() : "";
            if (pName.isEmpty()) continue;
            String key = pName.toLowerCase(Locale.ROOT);
            batDisplayName.putIfAbsent(key, pName);
            String team = r[2] != null ? r[2].toString().trim() : "";
            if (!team.isEmpty()) batTeamName.putIfAbsent(key, team);
            batByPlayer.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }

        List<CricketBatsmanMetric> battingList = new ArrayList<>();
        for (Map.Entry<String, List<Object[]>> entry : batByPlayer.entrySet()) {
            String key = entry.getKey();
            List<Object[]> rows = entry.getValue();
            int innings = rows.size();
            int matches = (int) rows.stream().map(r -> ((Number) r[0]).longValue()).distinct().count();
            int runs = rows.stream().mapToInt(r -> r[3] instanceof Number n ? n.intValue() : 0).sum();
            int balls = rows.stream().mapToInt(r -> r[4] instanceof Number n ? n.intValue() : 0).sum();
            int hs = rows.stream().mapToInt(r -> r[3] instanceof Number n ? n.intValue() : 0).max().orElse(0);
            int hundreds = (int) rows.stream().filter(r -> (r[3] instanceof Number n ? n.intValue() : 0) >= 100).count();
            int fifties = (int) rows.stream().filter(r -> {
                int v = r[3] instanceof Number n ? n.intValue() : 0;
                return v >= 50 && v < 100;
            }).count();
            double avg = innings > 0 ? Math.round((runs * 10.0) / innings) / 10.0 : 0.0;
            double sr = balls > 0 ? Math.round((runs * 1000.0) / balls) / 10.0 : 0.0;
            battingList.add(new CricketBatsmanMetric(
                    0, batDisplayName.get(key), batTeamName.getOrDefault(key, "—"),
                    matches, innings, runs, balls, 0, 0, hs, avg, sr, hundreds, fifties
            ));
        }
        battingList.sort((a, b) -> Integer.compare(b.runs(), a.runs()));
        List<CricketBatsmanMetric> topBatsmen = new ArrayList<>();
        for (int i = 0; i < Math.min(10, battingList.size()); i++) {
            CricketBatsmanMetric m = battingList.get(i);
            topBatsmen.add(new CricketBatsmanMetric(
                    i + 1, m.playerName(), m.teamName(), m.matches(), m.innings(), m.runs(), m.balls(),
                    m.fours(), m.sixes(), m.highestScore(), m.average(), m.strikeRate(), m.hundreds(), m.fifties()
            ));
        }

        jakarta.persistence.Query bowlQ = em.createNativeQuery(
                "SELECT cs.match_id, bw.player_name, bw.wickets, bw.overs " +
                "FROM bowling_entry bw " +
                "JOIN cricket_scorecard cs ON cs.id = bw.scorecard_id " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " + commFilter);
        if (targetCommunityId != null) bowlQ.setParameter("cid", targetCommunityId);
        @SuppressWarnings("unchecked")
        List<Object[]> bowlRows = bowlQ.getResultList();

        Map<String, List<Object[]>> bowlByPlayer = new LinkedHashMap<>();
        Map<String, String> bowlDisplayName = new LinkedHashMap<>();
        for (Object[] r : bowlRows) {
            String pName = r[1] != null ? r[1].toString().trim() : "";
            if (pName.isEmpty()) continue;
            String key = pName.toLowerCase(Locale.ROOT);
            bowlDisplayName.putIfAbsent(key, pName);
            bowlByPlayer.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }

        List<CricketBowlerMetric> bowlingList = new ArrayList<>();
        for (Map.Entry<String, List<Object[]>> entry : bowlByPlayer.entrySet()) {
            String key = entry.getKey();
            List<Object[]> rows = entry.getValue();
            int matches = (int) rows.stream().map(r -> ((Number) r[0]).longValue()).distinct().count();
            int wickets = rows.stream().mapToInt(r -> r[2] instanceof Number n ? n.intValue() : 0).sum();
            double overs = rows.stream().mapToDouble(r -> {
                if (r[3] == null) return 0.0;
                try { return Double.parseDouble(r[3].toString()); } catch (NumberFormatException ignored) { return 0.0; }
            }).sum();
            overs = Math.round(overs * 10.0) / 10.0;
            int bestW = rows.stream().mapToInt(r -> r[2] instanceof Number n ? n.intValue() : 0).max().orElse(0);
            String bestFigures = bestW > 0 ? bestW + "W" : "-";
            bowlingList.add(new CricketBowlerMetric(
                    0, bowlDisplayName.get(key), batTeamName.getOrDefault(key, "—"),
                    matches, overs, 0, wickets, 0.0, 0.0, 0.0, bestFigures
            ));
        }
        bowlingList.sort((a, b) -> Integer.compare(b.wickets(), a.wickets()));
        List<CricketBowlerMetric> topBowlers = new ArrayList<>();
        for (int i = 0; i < Math.min(10, bowlingList.size()); i++) {
            CricketBowlerMetric m = bowlingList.get(i);
            topBowlers.add(new CricketBowlerMetric(
                    i + 1, m.playerName(), m.teamName(), m.matches(), m.overs(), m.runsConceded(),
                    m.wickets(), m.average(), m.economy(), m.strikeRate(), m.bestFigures()
            ));
        }

        return new CricketAnalyticsSummary(totalScorecards, topBatsmen, topBowlers);
    }
}
