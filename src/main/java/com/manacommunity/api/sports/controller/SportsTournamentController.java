package com.manacommunity.api.sports.controller;
import com.manacommunity.api.dto.ContactDto;
import com.manacommunity.api.sports.email.SportsTournamentAnnouncementEmailDTO;
import com.manacommunity.api.sports.email.SportsTournamentEmailService;


import static com.manacommunity.api.constants.PermissionConstants.*;
import com.manacommunity.api.dto.SponsorDto;
import com.manacommunity.api.sports.dto.SportsTournamentAnnouncementRequest;
import com.manacommunity.api.sports.dto.SportsTournamentRequest;
import com.manacommunity.api.sports.dto.SportsTournamentResponse;
import com.manacommunity.api.sports.dto.SportsEventResponse;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.email.SportsTournamentAnnouncementService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.sports.service.SportsEventService;
import com.manacommunity.api.sports.service.SportsTournamentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/tournaments")
@RequiredArgsConstructor
public class SportsTournamentController {

    private final SportsTournamentService tournamentService;
    private final LoggedInUserService loggedInUserService;
    private final SportsEventService eventService;
    private final SportsTournamentAnnouncementService announcementService;
    private final com.manacommunity.api.sports.email.SportsTournamentEmailService tournamentEmailService;
    private final com.manacommunity.api.sports.service.SportsEventPhaseService phaseService;

    @GetMapping("/announcement/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<com.manacommunity.api.sports.email.SportsTournamentAnnouncementEmailDTO> announcement(@PathVariable Long id) {
        return ResponseEntity.ok(tournamentEmailService.getTournamentAnnouncement(id));
    }

    /** Rendered HTML preview of the announcement email (open in a browser). */
    @GetMapping(value = "/announcement/{id}/preview", produces = org.springframework.http.MediaType.TEXT_HTML_VALUE)
    @Transactional(readOnly = true)
    public ResponseEntity<String> announcementPreview(@PathVariable Long id) {
        return ResponseEntity.ok(tournamentEmailService.renderAnnouncementHtml(id));
    }

    @GetMapping("/all")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsTournamentResponse>> getAllTournaments(@AuthenticationPrincipal UserPrincipal principal) {
        List<SportsTournamentResponse> list = tournamentService.getAllTournaments().stream().map(this::toResponse).toList();
        phaseService.enrichTournamentResponses(list);
        return ResponseEntity.ok(list);
    }

    @GetMapping("/community")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsTournamentResponse>> getCommunityTournaments(
            @RequestParam(required = false) String sport,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();

        AppUser loggedInUser = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId;
        if (!loggedInUser.hasRole(ROLE_SUPER_ADMIN)) {
            targetCommunityId = loggedInUser.getCommunity() != null ? loggedInUser.getCommunity().getId() : null;
        }

        if (targetCommunityId == null) {
            return ResponseEntity.ok(Collections.emptyList());
        }
        List<SportsTournamentResponse> result = tournamentService.getCommunityTournaments(targetCommunityId)
                .stream().map(this::toResponse)
                .filter(t -> sport == null || sport.isBlank() || hasSport(t, sport))
                .filter(t -> status == null || status.isBlank() || (t.getRegistrationStatus() != null && t.getRegistrationStatus().equalsIgnoreCase(status)))
                .toList();
        phaseService.enrichTournamentResponses(result);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<SportsTournamentResponse> getTournamentById(@PathVariable Long id) {
        SportsTournamentResponse resp = toResponse(tournamentService.getTournamentById(id));
        phaseService.enrichTournamentResponses(List.of(resp));
        return ResponseEntity.ok(resp);
    }

    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> deleteTournament(@PathVariable Long id) {
        log.info("Deleting tournament id={}", id);
        tournamentService.deleteTournament(id);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    @PostMapping
    @Transactional
    public ResponseEntity<SportsTournamentResponse> createTournament(
            @Valid @RequestBody SportsTournamentRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        log.info("Creating tournament");
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        if (req.getCommunityId() == null && loggedInUser != null && loggedInUser.getCommunity() != null) {
            req.setCommunityId(loggedInUser.getCommunity().getId());
        }
        SportsTournament tournament = tournamentService.saveTournamentRecord(req, req.getAllowAdminChat());
        SportsTournamentResponse resp = toResponse(tournament);
        phaseService.enrichTournamentResponses(List.of(resp));
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    @PutMapping("/{id}/status")
    @Transactional
    public ResponseEntity<SportsTournamentResponse> updateStatus(
            @PathVariable Long id, @RequestParam String status) {
        log.info("Updating tournament status id={} status={}", id, status);
        SportsTournamentResponse resp = toResponse(tournamentService.updateStatus(id, status));
        phaseService.enrichTournamentResponses(List.of(resp));
        return ResponseEntity.ok(resp);
    }

    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    @PostMapping("/{id}/announce")
    @Transactional
    public ResponseEntity<Map<String, Object>> announce(
            @PathVariable Long id,
            @Valid @RequestBody SportsTournamentAnnouncementRequest req) {
        log.info("Announcing tournament id={}", id);
        SportsTournament tournament = tournamentService.getTournamentById(id);
        int sent = announcementService.announce(tournament, req);
        return ResponseEntity.ok(Map.of("sent", sent, "tournamentId", id));
    }

    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    @PostMapping("/{id}/notify-open")
    @Transactional
    public ResponseEntity<Map<String, Object>> notifyRegistrationOpen(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body) {
        log.info("Notifying registration open tournamentId={}", id);
        SportsTournament tournament = tournamentService.getTournamentById(id);
        String message = body != null && body.get("message") instanceof String m ? m
                : "Registration for " + tournament.getName() + " is now open!";
        boolean sendEmail = body == null || !Boolean.FALSE.equals(body.get("sendEmail"));
        boolean sendPush = body == null || !Boolean.FALSE.equals(body.get("sendPush"));

        SportsTournamentAnnouncementRequest req = new SportsTournamentAnnouncementRequest(
                "TOURNAMENT_OPEN",
                "Registration is now open — " + tournament.getName(),
                message, sendEmail, sendPush, null);
        int sent = announcementService.announce(tournament, req);
        return ResponseEntity.ok(Map.of("sent", sent, "tournamentId", id));
    }

    private boolean hasSport(SportsTournamentResponse t, String sport) {
        if (t.getSportsEvents() == null) return false;
        return t.getSportsEvents().stream()
                .anyMatch(e -> e.getSport() != null && e.getSport().getName() != null
                        && e.getSport().getName().equalsIgnoreCase(sport));
    }

    private SportsTournamentResponse toResponse(SportsTournament t) {
        List<SponsorDto> sponsorDtos = t.getSponsors() != null
                ? t.getSponsors().stream().map(s -> {
                    SponsorDto dto = new SponsorDto();
                    dto.setCategory(s.getCategory());
                    dto.setName(s.getName());
                    dto.setUrl(s.getUrl());
                    return dto;
                }).toList()
                : List.of();

        return SportsTournamentResponse.builder()
                .id(t.getId())
                .name(t.getName())
                .communityId(t.getCommunity() != null ? t.getCommunity().getId() : null)
                .communityName(t.getCommunity() != null ? t.getCommunity().getName() : null)
                .maxParticipants(t.getMaxParticipants())
                .description(t.getDescription())
                .eventDateStart(t.getEventDateStart())
                .eventDateEnd(t.getEventDateEnd())
                .registrationDateStart(t.getRegistrationDateStart())
                .registrationDateEnd(t.getRegistrationDateEnd())
                .startTime(t.getStartTime())
                .dueTime(t.getDueTime())
                .bannerImage(t.getBannerImage())
                .contactName(t.getContactName())
                .contactNumber(t.getContactNumber())
                .contactEmail(t.getContactEmail())
                .contacts(t.getContacts() != null
                        ? t.getContacts().stream().map(c -> com.manacommunity.api.dto.ContactDto.builder()
                            .id(c.getId()).name(c.getName()).title(c.getTitle())
                            .number(c.getNumber()).email(c.getEmail()).build()).toList()
                        : java.util.List.of())
                .otherContacts(t.getOtherContacts())
                .allowAdminChat(t.getAllowAdminChat())
                .registrationStatus(t.getRegistrationStatus() != null ? t.getRegistrationStatus().name() : null)
                .sponsors(sponsorDtos)
                .sportsEvents(t.getSportsEvents() != null
                        ? t.getSportsEvents().stream().map(e -> toEventResponse(e, t)).toList()
                        : List.of())
                .createdAt(t.getCreatedAt())
                .updatedAt(t.getUpdatedAt())
                .build();
    }

    private SportsEventResponse toEventResponse(SportsEvent e) {
        return toEventResponse(e, null);
    }

    private SportsEventResponse toEventResponse(SportsEvent e, SportsTournament fallbackTourney) {
        SportsEventResponse.SportRef sportRef = null;
        if (e.getSport() != null) {
            sportRef = SportsEventResponse.SportRef.builder()
                    .id(e.getSport().getId())
                    .name(e.getSport().getName())
                    .icon(e.getSport().getIcon())
                    .iconUrl(e.getSport().getIconUrl())
                    .build();
        }

        SportsEventResponse.CommunityRef communityRef = null;
        if (e.getCommunity() != null) {
            communityRef = SportsEventResponse.CommunityRef.builder()
                    .id(e.getCommunity().getId())
                    .name(e.getCommunity().getName())
                    .build();
        }

        SportsEventResponse.VenueRef venueRef = null;
        if (e.getVenue() != null) {
            venueRef = SportsEventResponse.VenueRef.builder()
                    .id(e.getVenue().getId())
                    .name(e.getVenue().getName())
                    .address(e.getVenue().getAddress())
                    .city(e.getVenue().getCity())
                    .area(e.getVenue().getArea())
                    .build();
        }

        SportsEventResponse.CreatedByRef createdByRef = null;
        if (e.getCreatedBy() != null) {
            createdByRef = SportsEventResponse.CreatedByRef.builder()
                    .id(e.getCreatedBy().getId())
                    .name(e.getCreatedBy().getFullName())
                    .email(e.getCreatedBy().getEmail())
                    .build();
        }

        List<SportsEventResponse.CategoryRef> categoryRefs = e.getCategories() != null
                ? e.getCategories().stream().map(c -> SportsEventResponse.CategoryRef.builder()
                        .id(c.getId())
                        .name(c.getName())
                        .categoryType(c.getCategory_type())
                        .description(c.getDescription())
                        .minAge(c.getMinAge())
                        .maxAge(c.getMaxAge())
                        .gender(c.getGender())
                        .type(c.getType())
                        .build()).toList()
                : List.of();

        List<SponsorDto> sponsorDtos = e.getSponsors() != null
                ? e.getSponsors().stream().map(s -> {
                    SponsorDto dto = new SponsorDto();
                    dto.setCategory(s.getCategory());
                    dto.setName(s.getName());
                    dto.setUrl(s.getUrl());
                    return dto;
                }).toList()
                : List.of();

        SportsTournament parentTourney = e.getTournament() != null ? e.getTournament() : fallbackTourney;
        SportsEventResponse.TournamentRef tournamentRef = null;
        if (parentTourney != null) {
            tournamentRef = SportsEventResponse.TournamentRef.builder()
                    .id(parentTourney.getId())
                    .name(parentTourney.getName())
                    .registrationStatus(parentTourney.getRegistrationStatus() != null
                            ? parentTourney.getRegistrationStatus().name() : null)
                    .build();
        }

        return SportsEventResponse.builder()
                .id(e.getId())
                .uuid(e.getUuid())
                .name(e.getName())
                .icon(e.getIcon())
                .minAge(e.getMinAge())
                .maxAge(e.getMaxAge())
                .minPlayers(e.getMinPlayers())
                .maxPlayers(e.getMaxPlayers())
                .requiredTeams(e.getRequiredTeams())
                .registrationFee(e.getRegistrationFee())
                .gender(e.getGender())
                .playersBorn(e.getPlayersBorn())
                .active(e.getActive())
                .adminApprovalRequired(e.getAdminApprovalRequired())
                .sport(sportRef)
                .community(communityRef)
                .venue(venueRef)
                .createdBy(createdByRef)
                .eventDateStart(e.getEventDateStart() != null ? e.getEventDateStart() : (e.getTournament() != null ? e.getTournament().getEventDateStart() : null))
                .eventDateEnd(e.getEventDateEnd() != null ? e.getEventDateEnd() : (e.getTournament() != null ? e.getTournament().getEventDateEnd() : null))
                .registrationDateStart(e.getRegistrationDateStart() != null ? e.getRegistrationDateStart() : (e.getTournament() != null ? e.getTournament().getRegistrationDateStart() : null))
                .registrationDateEnd(e.getRegistrationDateEnd() != null ? e.getRegistrationDateEnd() : (e.getTournament() != null ? e.getTournament().getRegistrationDateEnd() : null))
                .maxParticipants(e.getMaxParticipants() != null ? e.getMaxParticipants() : (e.getTournament() != null ? e.getTournament().getMaxParticipants() : null))
                .startTime(e.getStartTime() != null ? e.getStartTime() : (e.getTournament() != null ? e.getTournament().getStartTime() : null))
                .dueTime(e.getDueTime() != null ? e.getDueTime() : (e.getTournament() != null ? e.getTournament().getDueTime() : null))
                .status(e.getStatus() != null ? e.getStatus().name() : null)
                .auctionStatus(e.getAuctionStatus() != null ? e.getAuctionStatus().name() : null)
                .format(e.getFormat() != null ? e.getFormat().stream().map(Enum::name).toList() : java.util.List.of())
                .formats(e.getEventFormats() != null
                        ? e.getEventFormats().stream().map(f -> SportsEventResponse.FormatRef.builder()
                                .id(f.getId())
                                .format(f.getFormat() != null ? f.getFormat().name() : null)
                                .build()).toList()
                        : java.util.List.of())
                .tournamentType(e.getTournamentType() != null ? e.getTournamentType().name() : null)
                .categories(categoryRefs)
                .sponsors(sponsorDtos)
                .contactName(e.getContactName() != null ? e.getContactName() : (e.getTournament() != null ? e.getTournament().getContactName() : null))
                .contactNumber(e.getContactNumber() != null ? e.getContactNumber() : (e.getTournament() != null ? e.getTournament().getContactNumber() : null))
                .contactEmail(e.getContactEmail() != null ? e.getContactEmail() : (e.getTournament() != null ? e.getTournament().getContactEmail() : null))
                .contacts(e.getContacts() != null
                        ? e.getContacts().stream().map(c -> com.manacommunity.api.dto.ContactDto.builder()
                            .id(c.getId()).name(c.getName()).title(c.getTitle())
                            .number(c.getNumber()).email(c.getEmail()).build()).toList()
                        : java.util.List.of())
                .otherContacts(e.getOtherContacts() != null ? e.getOtherContacts() : (e.getTournament() != null ? e.getTournament().getOtherContacts() : null))
                .auctionEnabled(e.getAuctionEnabled())
                .bannerImage(e.getBannerImage() != null ? e.getBannerImage() : (e.getTournament() != null ? e.getTournament().getBannerImage() : null))
                .tournamentLevel(e.getTournamentLevel())
                .description(e.getDescription() != null ? e.getDescription() : (e.getTournament() != null ? e.getTournament().getDescription() : null))
                .disputeCommitteeIds(e.getDisputeCommittee() != null
                        ? e.getDisputeCommittee().stream().map(u -> u.getId()).toList()
                        : List.of())
                .tournament(tournamentRef)
                .createdAt(e.getCreatedAt())
                .updatedAt(e.getUpdatedAt())
                .build();
    }
}
