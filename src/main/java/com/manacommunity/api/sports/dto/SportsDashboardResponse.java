package com.manacommunity.api.sports.dto;
import com.manacommunity.api.sports.model.SportsEvent;


import com.manacommunity.api.dto.SponsorDto;
import java.time.LocalDate;
import java.util.List;

/**
 * Lean, purpose-built payload for the Sports Dashboard page. Replaces the four
 * separate "fat" calls the page used to make (open events, closed events,
 * my events, my registrations) — each of which serialised the full
 * {@code SportsEvent} graph — with a single response carrying only the fields
 * the dashboard actually renders.
 */
public record SportsDashboardResponse(
        Stats stats,
        List<EventCard> openRegistrations,
        List<EventCard> closedRegistrations,
        List<UpcomingEvent> myUpcomingEvents,
        List<MyRegistration> myRegistrations,
        List<TournamentCard> openTournaments
) {

    /** The four headline stat cards. */
    public record Stats(
            int yourRegistrations,
            int liveEvents,
            int openRegistrations,
            int upcomingTournaments
    ) {}

    /** A row in "Open for Registration" / "Closed Registrations". */
    public record EventCard(
            Long id,
            java.util.UUID uuid,
            String name,
            LocalDate eventDateStart,
            LocalDate eventDateEnd,
            String sportName,
            String categoryName,
            String venueName,
            Integer maxParticipants,
            Integer registeredCount,
            String registrationStatus,
            String auctionStatus,
            boolean teamSport,
            // The current user's registration for this event (if any) — drives the button state.
            Long myRegistrationId,
            String myRegistrationStatus,
            // Eligibility fields — used by the frontend to filter/badge categories.
            String gender,
            Integer minAge,
            Integer maxAge,
            List<String> formats,
            Boolean captainNominationOpen
    ) {
        public EventCard(
                Long id,
                java.util.UUID uuid,
                String name,
                LocalDate eventDateStart,
                LocalDate eventDateEnd,
                String sportName,
                String categoryName,
                String venueName,
                Integer maxParticipants,
                Integer registeredCount,
                String registrationStatus,
                String auctionStatus,
                boolean teamSport,
                Long myRegistrationId,
                String myRegistrationStatus,
                String gender,
                Integer minAge,
                Integer maxAge,
                List<String> formats
        ) {
            this(id, uuid, name, eventDateStart, eventDateEnd, sportName, categoryName, venueName,
                    maxParticipants, registeredCount, registrationStatus, auctionStatus, teamSport,
                    myRegistrationId, myRegistrationStatus, gender, minAge, maxAge, formats, false);
        }

        public EventCard(
                Long id,
                java.util.UUID uuid,
                String name,
                LocalDate eventDateStart,
                LocalDate eventDateEnd,
                String sportName,
                String categoryName,
                String venueName,
                Integer maxParticipants,
                Integer registeredCount,
                String registrationStatus,
                String auctionStatus,
                boolean teamSport,
                Long myRegistrationId,
                String myRegistrationStatus,
                String gender,
                Integer minAge,
                Integer maxAge
        ) {
            this(id, uuid, name, eventDateStart, eventDateEnd, sportName, categoryName, venueName,
                    maxParticipants, registeredCount, registrationStatus, auctionStatus, teamSport,
                    myRegistrationId, myRegistrationStatus, gender, minAge, maxAge, List.of(), false);
        }
    }

    /** A tournament with its child events grouped for "Open for Registration". */
    public record TournamentCard(
            Long id,
            String name,
            String bannerImage,
            LocalDate eventDateStart,
            LocalDate eventDateEnd,
            String registrationStatus,
            Long communityId,
            String communityName,
            String description,
            String contactName,
            String contactNumber,
            String contactEmail,
            String otherContacts,
            List<SponsorDto> sponsors,
            List<EventCard> events
    ) {}

    /** A row in "Your Upcoming Events" (also feeds the next-match timer & notifications). */
    public record UpcomingEvent(
            Long id,
            String name,
            String sportName,
            String venueName,
            String categoryName,
            String registrationStatus,
            LocalDate eventDateStart,
            String startTime,
            Long tournamentId,
            String tournamentName
    ) {}

    /** The current user's registrations — used for button states and captaincy. */
    public record MyRegistration(
            Long id,
            Long eventId,
            String eventName,
            LocalDate eventDateStart,
            String sportName,
            String categoryName,
            String eventRegistrationStatus,
            String status,
            String matchType,
            Boolean captainNomination,
            Boolean captainConfirmation,
            String playerName,
            String relation,
            Long familyMemberId,
            Long partnerUserId,
            Long partnerFamilyMemberId,
            String partnerName,
            String partnerPhone,
            String partnerFlatNumber,
            String partnerStatus,
            String partnerConfirmationStatus,
            String flatNumber,
            String partnerRelation,
            Integer partnerAge,
            String partnerGender
    ) {
        public MyRegistration(
                Long id,
                Long eventId,
                String eventName,
                LocalDate eventDateStart,
                String sportName,
                String categoryName,
                String eventRegistrationStatus,
                String status,
                String matchType,
                Boolean captainNomination,
                Boolean captainConfirmation,
                String playerName,
                String relation,
                Long familyMemberId,
                Long partnerUserId,
                Long partnerFamilyMemberId,
                String partnerName,
                String partnerPhone,
                String partnerFlatNumber,
                String partnerStatus,
                String partnerConfirmationStatus,
                String flatNumber
        ) {
            this(id, eventId, eventName, eventDateStart, sportName, categoryName,
                    eventRegistrationStatus, status, matchType, captainNomination,
                    captainConfirmation, playerName, relation, familyMemberId,
                    partnerUserId, partnerFamilyMemberId, partnerName, partnerPhone,
                    partnerFlatNumber, partnerStatus, partnerConfirmationStatus,
                    flatNumber, null, null, null);
        }

        public MyRegistration(
                Long id,
                Long eventId,
                String eventName,
                LocalDate eventDateStart,
                String sportName,
                String categoryName,
                String eventRegistrationStatus,
                String status,
                String matchType,
                Boolean captainNomination,
                Boolean captainConfirmation,
                String playerName,
                String relation,
                Long familyMemberId
        ) {
            this(id, eventId, eventName, eventDateStart, sportName, categoryName,
                    eventRegistrationStatus, status, matchType, captainNomination, captainConfirmation,
                    playerName, relation, familyMemberId,
                    null, null, null, null, null, null, null, null, null, null, null);
        }

        public MyRegistration(
                Long id,
                Long eventId,
                String eventName,
                LocalDate eventDateStart,
                String sportName,
                String categoryName,
                String eventRegistrationStatus,
                String status,
                String matchType,
                Boolean captainNomination,
                Boolean captainConfirmation
        ) {
            this(id, eventId, eventName, eventDateStart, sportName, categoryName,
                    eventRegistrationStatus, status, matchType, captainNomination, captainConfirmation,
                    null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null);
        }
    }
}
