package com.manacommunity.api.sports.service;
import com.manacommunity.api.sports.dto.SportsDashboardResponse.*;

import com.manacommunity.api.dto.SponsorDto;
import com.manacommunity.api.model.Community;

import static com.manacommunity.api.constants.PermissionConstants.*;
import com.manacommunity.api.sports.dto.SportsDashboardResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.sports.model.SportsPlayerCategory;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsEventStatus;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Assembles the Sports Dashboard in a single read-only pass, reusing the existing
 * {@link SportsEventService} reads and projecting each entity down to just the
 * fields the page renders. Runs in one transaction so the lazy associations
 * (sport / venue / category / tournament) are mapped while the session is open.
 */
@Service
@RequiredArgsConstructor
public class SportsDashboardService {

    private final SportsEventService eventService;
    private final SportsTournamentRepository tournamentRepo;
    private final SportsEventRepository eventRepo;
    private final SportsEventRegistrationRepository registrationRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SportsDashboardCacheService dashboardCacheService;

    @Transactional(readOnly = true)
    public SportsDashboardResponse getAll(AppUser user) {
        Stats stats = getStats(user);
        List<UpcomingEvent> upcoming = getUpcomingEvents(user);
        List<TournamentCard> open = getOpenTournaments(user);
        List<TournamentCard> closed = getClosedTournaments(user);
        List<MyRegistration> myRegs = getMyRegistrations(user);

        List<SportsDashboardResponse.EventCard> openCards = open.stream()
                .flatMap(t -> t.events().stream())
                .toList();
        List<SportsDashboardResponse.EventCard> closedCards = closed.stream()
                .flatMap(t -> t.events().stream())
                .toList();

        return new SportsDashboardResponse(stats, openCards, closedCards, upcoming, myRegs, open);
    }

    @Transactional(readOnly = true)
    public Stats getStats(AppUser user) {
        boolean isSuperAdmin = user.hasRole(ROLE_SUPER_ADMIN);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (dashboardCacheService != null) {
            return dashboardCacheService.getStats(user.getId(), isSuperAdmin, communityId,
                    () -> loadStatsFromDb(user, isSuperAdmin, communityId));
        }
        return loadStatsFromDb(user, isSuperAdmin, communityId);
    }

    private Stats loadStatsFromDb(AppUser user, boolean isSuperAdmin, Long communityId) {
        List<SportsEvent> openEvents = isSuperAdmin
                ? eventService.getAllOpenEvents()
                : (communityId != null ? eventService.getOpenEvents(communityId) : List.of());
        List<SportsEvent> myEvents = eventService.getMyEvents(user.getId());

        int liveCount = (int) (isSuperAdmin
                ? eventRepo.countByTournamentRegistrationStatus(SportsEventStatus.LIVE)
                : (communityId != null ? eventRepo.countByCommunityIdAndTournamentRegistrationStatus(communityId, SportsEventStatus.LIVE) : 0));

        List<SportsEventStatus> upcomingStatuses = List.of(
                SportsEventStatus.DRAFT,
                SportsEventStatus.REGISTRATION_OPEN
        );
        int upcomingTournamentsCount = (int) (isSuperAdmin
                ? tournamentRepo.countByRegistrationStatusIn(upcomingStatuses)
                : (communityId != null ? tournamentRepo.countByCommunityIdAndRegistrationStatusIn(communityId, upcomingStatuses) : 0));

        return new Stats(
                myEvents.size(),     // Your Registrations
                liveCount,           // Live Events
                openEvents.size(),   // Open Registrations
                upcomingTournamentsCount // Upcoming Tournaments
        );
    }

    @Transactional(readOnly = true)
    public List<UpcomingEvent> getUpcomingEvents(AppUser user) {
        if (dashboardCacheService != null) {
            return dashboardCacheService.getUpcomingEvents(user.getId(), () -> loadUpcomingEventsFromDb(user));
        }
        return loadUpcomingEventsFromDb(user);
    }

    private List<UpcomingEvent> loadUpcomingEventsFromDb(AppUser user) {
        List<SportsEvent> myEvents = eventService.getMyEvents(user.getId());
        return myEvents.stream()
                .map(this::toUpcomingEvent)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TournamentCard> getOpenTournaments(AppUser user) {
        boolean isSuperAdmin = user.hasRole(ROLE_SUPER_ADMIN);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        List<SportsEventRegistration> myRegs = eventService.getUserRegistrations(user.getId());

        Map<Long, SportsEventRegistration> regByEvent = myRegs.stream()
                .filter(r -> r.getEvent() != null && r.getEvent().getId() != null && r.getFamilyMember() == null)
                .collect(Collectors.toMap(
                        r -> r.getEvent().getId(),
                        Function.identity(),
                        (a, b) -> a)); // keep first on duplicate

        List<SportsTournament> openTournamentEntities = isSuperAdmin
                ? tournamentRepo.findByRegistrationStatusWithEvents(SportsEventStatus.REGISTRATION_OPEN)
                : (communityId != null
                    ? tournamentRepo.findByRegistrationStatusAndCommunityWithEvents(SportsEventStatus.REGISTRATION_OPEN, communityId)
                    : List.of());
        return buildTournamentCards(openTournamentEntities, regByEvent);
    }

    @Transactional(readOnly = true)
    public List<TournamentCard> getClosedTournaments(AppUser user) {
        boolean isSuperAdmin = user.hasRole(ROLE_SUPER_ADMIN);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        List<SportsEventRegistration> myRegs = eventService.getUserRegistrations(user.getId());

        Map<Long, SportsEventRegistration> regByEvent = myRegs.stream()
                .filter(r -> r.getEvent() != null && r.getEvent().getId() != null && r.getFamilyMember() == null)
                .collect(Collectors.toMap(
                        r -> r.getEvent().getId(),
                        Function.identity(),
                        (a, b) -> a)); // keep first on duplicate

        List<SportsTournament> closedTournamentEntities = isSuperAdmin
                ? tournamentRepo.findByRegistrationStatusWithEvents(SportsEventStatus.REGISTRATION_CLOSED)
                : (communityId != null
                    ? tournamentRepo.findByRegistrationStatusAndCommunityWithEvents(SportsEventStatus.REGISTRATION_CLOSED, communityId)
                    : List.of());
        return buildTournamentCards(closedTournamentEntities, regByEvent);
    }

    @Transactional(readOnly = true)
    public List<TournamentCard> getCompletedTournaments(AppUser user) {
        boolean isSuperAdmin = user.hasRole(ROLE_SUPER_ADMIN);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        List<SportsEventRegistration> myRegs = eventService.getUserRegistrations(user.getId());

        Map<Long, SportsEventRegistration> regByEvent = myRegs.stream()
                .filter(r -> r.getEvent() != null && r.getEvent().getId() != null && r.getFamilyMember() == null)
                .collect(Collectors.toMap(
                        r -> r.getEvent().getId(),
                        Function.identity(),
                        (a, b) -> a)); // keep first on duplicate

        List<SportsTournament> completedTournamentEntities = isSuperAdmin
                ? tournamentRepo.findByRegistrationStatusWithEvents(SportsEventStatus.COMPLETED)
                : (communityId != null
                    ? tournamentRepo.findByRegistrationStatusAndCommunityWithEvents(SportsEventStatus.COMPLETED, communityId)
                    : List.of());
        return buildTournamentCards(completedTournamentEntities, regByEvent);
    }

    @Transactional(readOnly = true)
    public List<MyRegistration> getMyRegistrations(AppUser user) {
        List<SportsEventRegistration> myRegs = eventService.getUserRegistrations(user.getId());
        return myRegs.stream()
                .filter(r -> r.getStatus() != SportsEventRegistration.RegistrationStatus.WITHDRAWN
                          && r.getStatus() != SportsEventRegistration.RegistrationStatus.REJECTED)
                .map(this::toMyRegistration)
                .toList();
    }

    // ── SportsTournament grouping ────────────────────────────────────────────

    private List<TournamentCard> buildTournamentCards(
            List<SportsTournament> tournaments,
            Map<Long, SportsEventRegistration> regByEvent) {

        // Collect all event IDs up front and bulk-fetch registration counts in one query
        List<Long> allEventIds = tournaments.stream()
                .flatMap(t -> t.getSportsEvents() != null ? t.getSportsEvents().stream() : java.util.stream.Stream.empty())
                .map(SportsEvent::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        Map<Long, Integer> regCountByEvent = new HashMap<>();
        if (!allEventIds.isEmpty()) {
            registrationRepo.countActiveByEventIdIn(allEventIds)
                    .forEach(row -> regCountByEvent.put((Long) row[0], ((Number) row[1]).intValue()));
        }

        List<TournamentCard> cards = new ArrayList<>();
        for (SportsTournament t : tournaments) {
            List<SportsEvent> childEvents = t.getSportsEvents() != null ? t.getSportsEvents() : List.of();
            List<EventCard> eventCards = childEvents.stream()
                    .filter(e -> e.getActive() == null || e.getActive())
                    .map(e -> toEventCard(e, regByEvent.get(e.getId()), regCountByEvent.getOrDefault(e.getId(), 0)))
                    .toList();
            List<SponsorDto> sponsorDtos = t.getSponsors() != null
                    ? t.getSponsors().stream().map(s -> {
                        SponsorDto dto = new SponsorDto();
                        dto.setCategory(s.getCategory());
                        dto.setName(s.getName());
                        dto.setUrl(s.getUrl());
                        return dto;
                    }).toList()
                    : List.of();
            cards.add(new TournamentCard(
                    t.getId(),
                    t.getName(),
                    t.getBannerImage(),
                    t.getEventDateStart(),
                    t.getEventDateEnd(),
                    t.getRegistrationStatus() != null ? t.getRegistrationStatus().name() : null,
                    t.getCommunity() != null ? t.getCommunity().getId() : null,
                    t.getCommunity() != null ? t.getCommunity().getName() : null,
                    t.getDescription(),
                    t.getContactName(),
                    t.getContactNumber(),
                    t.getContactEmail(),
                    t.getOtherContacts(),
                    sponsorDtos,
                    eventCards
            ));
        }
        return cards;
    }

    // ── Mapping helpers ───────────────────────────────────────────────

    private EventCard toEventCard(SportsEvent e, SportsEventRegistration myReg, int regCount) {
        SportsPlayerCategory firstCat = (e.getCategories() != null && !e.getCategories().isEmpty())
                ? e.getCategories().stream().filter(Objects::nonNull).findFirst().orElse(null)
                : null;
        Integer minAge = e.getMinAge() != null ? e.getMinAge() : (firstCat != null ? firstCat.getMinAge() : null);
        Integer maxAge = e.getMaxAge() != null ? e.getMaxAge() : (firstCat != null ? firstCat.getMaxAge() : null);
        String gender = (e.getGender() != null && !e.getGender().isBlank()) ? e.getGender()
                : (firstCat != null ? firstCat.getGender() : null);
        List<String> formats = e.getFormat() != null
                ? e.getFormat().stream().filter(Objects::nonNull).map(Enum::name).toList()
                : List.of();
        return new EventCard(
                e.getId(),
                e.getUuid(),
                e.getName(),
                e.getEventDateStart(),
                e.getEventDateEnd(),
                e.getSport() != null ? e.getSport().getName() : null,
                firstCategoryName(e),
                e.getVenue() != null ? e.getVenue().getName() : null,
                e.getMaxParticipants(),
                regCount,
                registrationStatus(e),
                e.getAuctionStatus() != null ? e.getAuctionStatus().name() : null,
                isTeamSport(e),
                myReg != null ? myReg.getId() : null,
                myReg != null && myReg.getStatus() != null ? myReg.getStatus().name() : null,
                gender,
                minAge,
                maxAge,
                formats,
                Boolean.TRUE.equals(e.getCaptainNominationOpen())
        );
    }

    private UpcomingEvent toUpcomingEvent(SportsEvent e) {
        return new UpcomingEvent(
                e.getId(),
                e.getName(),
                e.getSport() != null ? e.getSport().getName() : null,
                e.getVenue() != null ? e.getVenue().getName() : null,
                firstCategoryName(e),
                registrationStatus(e),
                e.getEventDateStart(),
                e.getStartTime(),
                e.getTournament() != null ? e.getTournament().getId() : null,
                e.getTournament() != null ? e.getTournament().getName() : null
        );
    }

    private MyRegistration toMyRegistration(SportsEventRegistration r) {
        SportsEvent e = r.getEvent();
        Long familyMemberId = r.getFamilyMember() != null ? r.getFamilyMember().getId() : null;
        Long partnerUserId = r.getPartner() != null ? r.getPartner().getId()
                : (r.getPartnerFamilyMember() != null && r.getPartnerFamilyMember().getUser() != null ? r.getPartnerFamilyMember().getUser().getId() : null);
        Long partnerFamilyMemberId = r.getPartnerFamilyMember() != null ? r.getPartnerFamilyMember().getId() : null;
        String pName = null;
        String pRelation = null;
        Integer pAge = null;
        String pGender = null;
        if (r.getPartnerFamilyMember() != null) {
            pName = r.getPartnerFamilyMember().getName();
            pRelation = r.getPartnerFamilyMember().getRelation();
            pAge = r.getPartnerFamilyMember().getAge();
            pGender = r.getPartnerFamilyMember().getGender();
        } else if (r.getPartner() != null) {
            pName = r.getPartner().getFullName();
        }
        String pPhone = null;
        String pFlat = null;
        if (r.getPartnerFamilyMember() != null) {
            pPhone = r.getPartnerFamilyMember().getPhone();
            if (r.getPartnerFamilyMember().getUser() != null) {
                if (pPhone == null || pPhone.isBlank()) {
                    pPhone = r.getPartnerFamilyMember().getUser().getPhone();
                }
                pFlat = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        r.getPartnerFamilyMember().getUser().getBlock(),
                        r.getPartnerFamilyMember().getUser().getFlatNo());
            }
        }
        if (pPhone == null && r.getPartner() != null) {
            pPhone = r.getPartner().getPhone();
        }
        if (pFlat == null && r.getPartner() != null) {
            pFlat = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                    r.getPartner().getBlock(),
                    r.getPartner().getFlatNo());
        }
        String pStatus = r.getPartnerConfirmationStatus() != null ? r.getPartnerConfirmationStatus().name() : null;
        String flatNumber = r.getFlatNumber();
        if (r.getUser() != null) {
            flatNumber = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                    r.getUser().getBlock(),
                    flatNumber != null && !flatNumber.isBlank() ? flatNumber : r.getUser().getFlatNo());
        } else if (flatNumber != null) {
            flatNumber = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(null, flatNumber);
        }

        String resolvedPlayerName = (r.getFamilyMember() != null && r.getFamilyMember().getName() != null && !r.getFamilyMember().getName().isBlank())
                ? r.getFamilyMember().getName()
                : r.getPlayerName();
        String resolvedRelation = (r.getFamilyMember() != null && r.getFamilyMember().getRelation() != null && !r.getFamilyMember().getRelation().isBlank())
                ? r.getFamilyMember().getRelation()
                : r.getRelation();

        return new MyRegistration(
                r.getId(),
                e != null ? e.getId() : null,
                e != null ? e.getName() : null,
                e != null ? e.getEventDateStart() : null,
                e != null && e.getSport() != null ? e.getSport().getName() : null,
                r.getCategory() != null ? r.getCategory().getName() : null,
                e != null ? registrationStatus(e) : null,
                r.getStatus() != null ? r.getStatus().name() : null,
                r.getMatchType() != null ? r.getMatchType().name() : null,
                r.getCaptainNomination(),
                r.getCaptainConfirmation(),
                resolvedPlayerName,
                resolvedRelation,
                familyMemberId,
                partnerUserId,
                partnerFamilyMemberId,
                pName,
                pPhone,
                pFlat,
                pStatus,
                pStatus,
                flatNumber,
                pRelation,
                pAge,
                pGender
        );
    }

    /** Event status lives on the event or linked tournament (REGISTRATION_OPEN / CLOSED / LIVE …). */
    private String registrationStatus(SportsEvent e) {
        if (e.getStatus() == SportsEventStatus.REGISTRATION_CLOSED
                || e.getStatus() == SportsEventStatus.COMPLETED
                || e.getStatus() == SportsEventStatus.CANCELLED) {
            return e.getStatus().name();
        }
        SportsTournament t = e.getTournament();
        if (t != null && t.getRegistrationStatus() != null) {
            if (t.getRegistrationStatus() == SportsEventStatus.REGISTRATION_CLOSED
                    || t.getRegistrationStatus() == SportsEventStatus.COMPLETED
                    || t.getRegistrationStatus() == SportsEventStatus.CANCELLED) {
                return t.getRegistrationStatus().name();
            }
        }
        if (e.getStatus() != null) {
            return e.getStatus().name();
        }
        if (t != null && t.getRegistrationStatus() != null) {
            return t.getRegistrationStatus().name();
        }
        return null;
    }

    private boolean isTeamSport(SportsEvent e) {
        List<SportsEvent.MatchFormat> format = e.getFormat();
        return format != null && format.contains(SportsEvent.MatchFormat.TEAM);
    }

    private String firstCategoryName(SportsEvent e) {
        if (e.getCategories() == null || e.getCategories().isEmpty()) return null;
        return e.getCategories().stream()
                .filter(Objects::nonNull)
                .map(SportsPlayerCategory::getName)
                .findFirst()
                .orElse(null);
    }
}
