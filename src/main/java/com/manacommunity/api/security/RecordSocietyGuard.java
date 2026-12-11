package com.manacommunity.api.security;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.Map;

/**
 * Changing an event or sports record takes more than the right role: the record has to belong to the caller's
 * own society. The rules are listed here, by address, so that one place covers every action on a record.
 *
 * <p>Only requests that change something are checked. A record that names no society is left to the role
 * rules, as before. For tournaments, a society that has accepted an invitation from the host counts too.</p>
 */
public class RecordSocietyGuard implements HandlerInterceptor {

    /**
     * @param path        the address as the controller declares it
     * @param andBelow    whether addresses under it are covered as well
     * @param variable    the part of the address that holds the record's id
     * @param tournament  whether partner societies are let in
     * @param query       finds the record's society from {@code :id}
     */
    record Rule(String path, boolean andBelow, String variable, String record, boolean tournament, String query) {
        boolean covers(String pattern) {
            return pattern.equals(path) || (andBelow && pattern.startsWith(path + "/"));
        }
    }

    private static final String THROUGH_EVENT = " r left join r.community c left join r.event e "
            + "left join e.community ec where r.id = :id";
    private static final String OWN = " r left join r.community c where r.id = :id";

    private static final String CONFIG = "select coalesce(c.id, ec.id) from SportsTournamentConfig" + THROUGH_EVENT;
    private static final String MATCH = throughConfig("SportsTournamentMatch");
    private static final String TOURNAMENT = "select c.id from SportsTournament" + OWN;

    static final List<Rule> RULES = List.of(
            event("/api/events/tasks/{id}", "id", "Task", "EventTask"),
            event("/api/events/volunteers/{id}", "id", "Volunteer", "EventVolunteer"),
            event("/api/events/gallery/{id}", "id", "Gallery item", "EventGalleryItem"),
            event("/api/events/programs/{id}", "id", "Programme", "EventProgram"),
            event("/api/events/sponsors/{id}", "id", "Sponsor", "EventSponsor"),
            new Rule("/api/events/venues/{id}", true, "id", "Venue", false, "select c.id from EventVenue" + OWN),
            new Rule("/api/events/pooja-schedules/{id}", true, "id", "Schedule", false,
                    "select r.communityId from EventPoojaSchedule r where r.id = :id"),
            new Rule("/api/events/{eventId}/notifications", true, "eventId", "Event", false,
                    "select c.id from EventCommunity" + OWN),
            // Exactly this address: residents register for events at addresses below it.
            new Rule("/api/v1/events/{id}", false, "id", "Event", false, "select c.id from EventCommunity" + OWN),
            new Rule("/api/v1/events/registrations/{regId}", true, "regId", "Registration", false,
                    "select coalesce(c.id, ec.id) from EventBookingRegistration r left join r.community c "
                            + "left join EventCommunity e on e.id = r.mainEventId left join e.community ec "
                            + "where r.id = :id"),

            sport("/api/tournament/config/{id}", "id", "Tournament", CONFIG),
            sport("/api/tournament/{configId}", "configId", "Tournament", CONFIG),
            sport("/api/tournament/match/{matchId}", "matchId", "Match", MATCH),
            sport("/api/tournament/matches/{matchId}", "matchId", "Match", MATCH),
            sport("/api/tournament/match/race/{matchId}", "matchId", "Match", MATCH),
            sport("/api/tournament/match/generic/{matchId}", "matchId", "Match", MATCH),
            sport("/api/tournament/match/generic/match/{matchId}", "matchId", "Match", MATCH),
            // Only the scorecard: anyone watching may add photos and ratings to a match.
            sport("/api/sports/matches/{matchId}/scorecard", "matchId", "Match", MATCH),
            sport("/api/tournament/stages/{stageId}", "stageId", "Stage", throughConfig("SportsTournamentStage")),
            sport("/api/tournament/reserve-days/{reserveDayId}", "reserveDayId", "Reserve day",
                    throughConfig("SportsTournamentReserveDay")),
            sport("/api/tournaments/{id}", "id", "Tournament", TOURNAMENT),
            sport("/api/tournaments/{tournamentId}", "tournamentId", "Tournament", TOURNAMENT),
            sport("/api/notifications/tournament/{tournamentId}", "tournamentId", "Tournament", TOURNAMENT),
            sport("/api/sports/events/{eventId}/external-forms", "eventId", "Event",
                    "select c.id from SportsEvent" + OWN),
            sport("/api/sports/external-forms/{formId}", "formId", "Form",
                    "select coalesce(c.id, ec.id) from SportsExternalForm" + THROUGH_EVENT),
            sport("/api/sports/external-forms/responses/{responseId}", "responseId", "Response",
                    "select coalesce(c.id, ec.id) from SportsExternalResponse r join r.form f "
                            + "left join f.community c left join f.event e left join e.community ec where r.id = :id"),
            new Rule("/api/sports/vendor/facilities/{id}", true, "id", "Facility", false,
                    "select c.id from SportsVenue" + OWN),
            new Rule("/api/sports/vendor/facilities/{facilityId}", true, "facilityId", "Facility", false,
                    "select c.id from SportsVenue" + OWN),
            new Rule("/api/sports/vendor/courts/{courtId}", true, "courtId", "Court", false,
                    "select c.id from SportsCourt r join r.venue v left join v.community c where r.id = :id"));

    private final EntityManagerFactory factory;

    public RecordSocietyGuard(EntityManagerFactory factory) {
        this.factory = factory;
        // A mistake in a query should stop the server starting, not fail the first request that needs it.
        try (EntityManager entities = factory.createEntityManager()) {
            RULES.forEach(rule -> entities.createQuery(rule.query(), Long.class));
        }
    }

    private static Rule event(String path, String variable, String record, String entity) {
        return new Rule(path, true, variable, record, false, "select coalesce(c.id, ec.id) from " + entity + THROUGH_EVENT);
    }

    private static Rule sport(String path, String variable, String record, String query) {
        return new Rule(path, !path.endsWith("/scorecard"), variable, record, true, query);
    }

    private static String throughConfig(String entity) {
        return "select coalesce(c.id, ec.id) from " + entity + " r join r.config f left join f.community c "
                + "left join f.event e left join e.community ec where r.id = :id";
    }

    static Rule ruleFor(String pattern) {
        // An invited society answers its invitation at an address under the host's tournament.
        if (pattern.contains("/federation/")) {
            return null;
        }
        return RULES.stream().filter(rule -> rule.covers(pattern)).findFirst().orElse(null);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
            return true;
        }
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        Rule rule = pattern == null ? null : ruleFor(pattern.toString());
        if (rule == null || !(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> parts)) {
            return true;
        }
        Long id = number(parts.get(rule.variable()));
        if (id == null) {
            return true;
        }
        try (EntityManager entities = factory.createEntityManager()) {
            List<Long> found = entities.createQuery(rule.query(), Long.class).setParameter("id", id).getResultList();
            Long society = found.isEmpty() ? null : found.get(0);
            if (society == null || AccessRules.isCallersSociety(society)) {
                return true;
            }
            if (rule.tournament() && entities.createQuery(
                            "select l.partnerCommunityId from InterCommunityTournamentLink l "
                                    + "where l.hostCommunityId = :host and l.status = 'ACCEPTED'", Long.class)
                    .setParameter("host", society).getResultList().stream().anyMatch(AccessRules::isCallersSociety)) {
                return true;
            }
            AccessRules.requireCallersSociety(society, rule.record());
        }
        return true;
    }

    private static Long number(Object value) {
        try {
            return value == null ? null : Long.valueOf(value.toString());
        } catch (NumberFormatException notAnId) {
            return null;
        }
    }
}
