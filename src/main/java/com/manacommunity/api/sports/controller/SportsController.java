package com.manacommunity.api.sports.controller;
import com.manacommunity.api.dto.ContactDto;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.model.SportsTournament;


import com.manacommunity.api.user.model.AppUser;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.sports.dto.SportsPlayerCategoryRequest;
import com.manacommunity.api.dto.RegistrationRequest;
import com.manacommunity.api.dto.TeamRegistrationRequest;
import com.manacommunity.api.dto.SponsorDto;
import com.manacommunity.api.sports.dto.SportsEventRequest;
import com.manacommunity.api.sports.dto.SportsEventResponse;
import com.manacommunity.api.sports.dto.SportsRegistrationResponse;
import com.manacommunity.api.sports.dto.SportsCommunityFamilyMemberResponse;
import com.manacommunity.api.sports.dto.SportsMetaRequest;
import com.manacommunity.api.sports.dto.SportsMetaResponse;
import com.manacommunity.api.sports.dto.SportsTournamentRequest;
import com.manacommunity.api.sports.dto.SportsTournamentResponse;
import com.manacommunity.api.sports.dto.SportsEventRegistrationDetailsResponse;
import com.manacommunity.api.sports.dto.SportsBatchStatusRequest;
import com.manacommunity.api.sports.dto.SportsBatchDeleteRequest;
import com.manacommunity.api.sports.dto.SportsMultiUnregisterRequest;
import com.manacommunity.api.sports.dto.SportsMultiUnregisterResponse;
import com.manacommunity.api.sports.dto.SportsMultiRegisterRequest;
import com.manacommunity.api.sports.dto.SportsMultiRegisterResponse;
import com.manacommunity.api.exception.DuplicateResourceException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import com.manacommunity.api.model.*;
import com.manacommunity.api.sports.repository.SportsPlayerCategoryRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.LoggedInUserService.ResolvedUser;
import com.manacommunity.api.sports.service.SportsEventService;
import com.manacommunity.api.sports.service.SportsTournamentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsEventCsvImportService;
import org.springframework.web.multipart.MultipartFile;
import static com.manacommunity.api.constants.permissions.SportsPermissions.*;
import static com.manacommunity.api.constants.PermissionConstants.ROLE_ADMIN;
import static com.manacommunity.api.constants.PermissionConstants.ROLE_COMMUNITY_ADMIN;
import static com.manacommunity.api.constants.PermissionConstants.ROLE_SPORTS_ADMIN;
import static com.manacommunity.api.constants.PermissionConstants.ROLE_SUPER_ADMIN;

import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;

@Slf4j
@RestController
@RequestMapping("/api/sports")
@RequiredArgsConstructor
public class SportsController {

    private final SportsEventService eventService;
    private final SportsMetaRepository sportMetaRepo;
    private final SportsPlayerCategoryRepository categoryRepo;
    private final LoggedInUserService loggedInUserService;
    private final SportsTournamentService tournamentService;
    private final PermissionCheckService permissionCheckService;
    private final SportsEventCsvImportService csvImportService;
    private final SportsEventRegistrationRepository registrationRepo;
    private final AppUserRepository appUserRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final com.manacommunity.api.sports.service.SportsEventPhaseService phaseService;

    @GetMapping("/meta")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsMetaResponse>> getAllSports(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN, VIEW_SPORTS_MENU);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        var cacheControl = org.springframework.http.CacheControl
                .maxAge(300, java.util.concurrent.TimeUnit.SECONDS)
                .cachePrivate();
        if (ctx.superAdmin()) {
            return ResponseEntity.ok().cacheControl(cacheControl)
                    .body(sportMetaRepo.findByActiveTrue().stream()
                            .map(this::toSportsMetaResponse).toList());
        }
        if (ctx.communityId() == null) {
            return ResponseEntity.ok().cacheControl(cacheControl).body(Collections.emptyList());
        }
        return ResponseEntity.ok().cacheControl(cacheControl)
                .body(sportMetaRepo.findActiveByCommunity(ctx.communityId()).stream()
                        .map(this::toSportsMetaResponse).toList());
    }

    @PostMapping("/meta")
    public ResponseEntity<SportsMetaResponse> createSport(
            @Valid @RequestBody SportsMetaRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        String name = request.name() != null ? request.name().trim() : "";
        log.info("Creating sport name={}", name);

        Long communityId = null;
        if (principal != null) {
            ResolvedUser ctx = loggedInUserService.resolveContext(principal);
            if (!ctx.superAdmin() && ctx.communityId() != null) {
                communityId = ctx.communityId();
            }
        }

        // If sport already exists in this scope (even if inactive/soft-deleted),
        // re-activate and update it instead of throwing a unique constraint violation (409 Conflict).
        Optional<SportsMeta> existingOpt = sportMetaRepo.findByNameAndCommunity(name, communityId);
        if (existingOpt.isPresent()) {
            SportsMeta existing = existingOpt.get();
            log.info("Sport '{}' already exists in scope (id={}, active={}). Re-activating / updating.",
                    name, existing.getId(), existing.getActive());
            existing.setName(name);
            if (request.icon() != null && !request.icon().isBlank()) {
                existing.setIcon(request.icon());
            }
            if (request.iconUrl() != null) {
                existing.setIconUrl(request.iconUrl());
            }
            if (request.formats() != null && !request.formats().isEmpty()) {
                existing.setFormats(request.formats());
            }
            existing.setActive(request.active() != null ? request.active() : true);
            SportsMeta saved = sportMetaRepo.save(existing);
            return ResponseEntity.ok(toSportsMetaResponse(saved));
        }

        SportsMeta sport = SportsMeta.builder()
                .name(name)
                .icon(request.icon())
                .iconUrl(request.iconUrl())
                .formats(request.formats() != null ? request.formats() : List.of())
                .active(request.active() != null ? request.active() : true)
                .communityId(communityId)
                .build();
        SportsMeta saved = sportMetaRepo.save(sport);
        return ResponseEntity.status(HttpStatus.CREATED).body(toSportsMetaResponse(saved));
    }

    @PutMapping("/meta/{id}")
    public ResponseEntity<SportsMetaResponse> updateSport(
            @PathVariable Long id,
            @Valid @RequestBody SportsMetaRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Updating sport id={}", id);
        SportsMeta sport = sportMetaRepo.findById(id)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("Sport", id));
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (sport.getCommunityId() == null) {
            if (!ctx.superAdmin()) {
                throw new UnauthorizedActionException("You do not have permission to modify this sport.");
            }
        } else if (!ctx.superAdmin()) {
            if (ctx.communityId() == null || !ctx.communityId().equals(sport.getCommunityId())) {
                throw new UnauthorizedActionException("You do not have permission to modify this sport.");
            }
        }

        String name = request.name() != null ? request.name().trim() : sport.getName();
        Optional<SportsMeta> duplicate = sportMetaRepo.findByNameAndCommunity(name, sport.getCommunityId());
        if (duplicate.isPresent() && !duplicate.get().getId().equals(id)) {
            throw new DuplicateResourceException("Sport", "name", name);
        }

        sport.setName(name);
        sport.setIcon(request.icon());
        sport.setIconUrl(request.iconUrl());
        if (request.formats() != null) {
            sport.setFormats(request.formats());
        }
        if (request.active() != null) {
            sport.setActive(request.active());
        }
        return ResponseEntity.ok(toSportsMetaResponse(sportMetaRepo.save(sport)));
    }

    @DeleteMapping("/meta/{id}")
    public ResponseEntity<Void> deleteSport(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, DELETE_SPORTS_MAIN);
        log.info("Deleting sport id={}", id);
        SportsMeta sport = sportMetaRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("SportsMeta", id));
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (sport.getCommunityId() == null) {
            if (!ctx.superAdmin()) {
                throw new UnauthorizedActionException("You do not have permission to delete this sport.");
            }
        } else if (!ctx.superAdmin()) {
            if (ctx.communityId() == null || !ctx.communityId().equals(sport.getCommunityId())) {
                throw new UnauthorizedActionException("You do not have permission to delete this sport.");
            }
        }
        sport.setActive(false);
        sportMetaRepo.save(sport);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/events")
    @Transactional
    public ResponseEntity<SportsEventResponse> createSportsEvent(
            @Valid @RequestBody SportsEventRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Creating sports event");
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (!ctx.superAdmin()) {
            req.setCommunityId(ctx.communityId());
        }
        SportsEvent created = eventService.createEvent(req, ctx.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toEnrichedEventResponse(created));
    }

    @PutMapping("/events/{id}/status")
    @Transactional
    public ResponseEntity<SportsEventResponse> updateStatus(
            @PathVariable Long id, @RequestParam String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Updating event status id={} status={}", id, status);
        return ResponseEntity.ok(toEnrichedEventResponse(eventService.updateStatus(id, status)));
    }

    @PutMapping("/events/batch/status")
    @Transactional
    public ResponseEntity<List<SportsEventResponse>> batchUpdateStatus(
            @Valid @RequestBody SportsBatchStatusRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Batch updating event status count={} status={}", req.getEventIds().size(), req.getStatus());
        List<SportsEvent> updated = eventService.batchUpdateStatus(req.getEventIds(), req.getStatus());
        return ResponseEntity.ok(toEnrichedEventList(updated));
    }

    @PostMapping("/events/batch/status")
    @Transactional
    public ResponseEntity<List<SportsEventResponse>> batchUpdateStatusPost(
            @Valid @RequestBody SportsBatchStatusRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return batchUpdateStatus(req, principal);
    }

    @PutMapping("/events/{id}/captain-nominations")
    @Transactional
    public ResponseEntity<SportsEventResponse> toggleCaptainNominations(
            @PathVariable Long id,
            @RequestParam boolean open,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_PLAYER_POOL, CREATE_EDIT_TEAMS_DASHBOARD, CREATE_EDIT_SPORTS_MAIN);
        log.info("Updating captain nominations eventId={} open={}", id, open);
        return ResponseEntity.ok(toEnrichedEventResponse(eventService.setCaptainNominationOpen(id, open)));
    }

    @PutMapping("/tournaments/{id}")
    @Transactional
    public ResponseEntity<SportsEventResponse> updateTournament(
            @PathVariable Long id, @RequestBody SportsTournamentRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Updating tournament id={}", id);
        // Update the existing tournament in place (never insert a duplicate).
        SportsTournament tournament = tournamentService.updateTournamentRecord(id, req, req.getAllowAdminChat());
        // Respond with the tournament's primary linked event when it has one;
        // fall back to null for tournaments that have no events yet.
        SportsEvent mainEvent = (tournament.getSportsEvents() != null && !tournament.getSportsEvents().isEmpty())
                ? tournament.getSportsEvents().get(0)
                : null;
        return ResponseEntity.ok(mainEvent != null ? toEnrichedEventResponse(mainEvent) : null);
    }

    @PutMapping("/events/{id}")
    @Transactional
    public ResponseEntity<SportsEventResponse> updateSportsEvent(
            @PathVariable Long id, @Valid @RequestBody SportsEventRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Updating sports event id={}", id);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (!ctx.superAdmin()) {
            req.setCommunityId(ctx.communityId());
        }
        return ResponseEntity.ok(toEnrichedEventResponse(eventService.updateEvent(id, req)));
    }

    @DeleteMapping("/events/{id}")
    public ResponseEntity<Void> deleteSportsEvent(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, DELETE_SPORTS_MAIN);
        log.info("Deleting sports event id={}", id);
        eventService.deleteEvent(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/events/batch/delete")
    public ResponseEntity<Void> batchDeleteEvents(
            @Valid @RequestBody SportsBatchDeleteRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, DELETE_SPORTS_MAIN);
        log.info("Batch deleting events count={}", req.getEventIds().size());
        eventService.batchDeleteEvents(req.getEventIds());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/events/batch")
    public ResponseEntity<Void> batchDeleteEventsDelete(
            @Valid @RequestBody SportsBatchDeleteRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return batchDeleteEvents(req, principal);
    }

    @DeleteMapping("/tournaments/{id}")
    public ResponseEntity<Void> deleteSportsTournament(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, DELETE_SPORTS_MAIN);
        log.info("Deleting tournament id={}", id);
        tournamentService.deleteTournament(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/events/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<SportsEventResponse> getEventById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        try {
            return ResponseEntity.ok(toEnrichedEventResponse(eventService.getEventById(id)));
        } catch (ResourceNotFoundException e) {
            // Fallback: check if id is a tournament ID
            SportsTournament tournament = tournamentService.getTournamentById(id);
            SportsEvent mainEvent = (tournament.getSportsEvents() != null && !tournament.getSportsEvents().isEmpty())
                    ? tournament.getSportsEvents().get(0)
                    : null;
            if (mainEvent != null) {
                return ResponseEntity.ok(toEnrichedEventResponse(mainEvent));
            }
            throw e;
        }
    }

    @GetMapping("/tournaments/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<?> getTournamentById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        try {
            SportsTournament tournament = tournamentService.getTournamentById(id);
            SportsTournamentResponse tr = toTournamentResponse(tournament);
            phaseService.enrichTournamentResponses(List.of(tr));
            return ResponseEntity.ok(tr);
        } catch (ResourceNotFoundException e) {
            // Fallback for legacy calls that pass eventId to /tournaments/{id}
            SportsEvent event = eventService.getEventById(id);
            return ResponseEntity.ok(toEnrichedEventResponse(event));
        }
    }

    @GetMapping("/events/by-uuid/{uuid}")
    @Transactional(readOnly = true)
    public ResponseEntity<SportsEventResponse> getEventByUuid(@PathVariable java.util.UUID uuid) {
        return ResponseEntity.ok(toEnrichedEventResponse(eventService.getEventByUuid(uuid)));
    }

    @GetMapping({"/events/{uuidOrId}/registration-details", "/events/by-uuid/{uuidOrId}/registration-details"})
    @Transactional(readOnly = true)
    public ResponseEntity<SportsEventRegistrationDetailsResponse> getRegistrationDetails(
            @PathVariable String uuidOrId,
            @AuthenticationPrincipal UserPrincipal principal) {
        SportsEvent resolvedEvent = null;
        try {
            java.util.UUID uuid = java.util.UUID.fromString(uuidOrId);
            resolvedEvent = eventService.getEventByUuid(uuid);
        } catch (IllegalArgumentException e) {
            Long id = Long.parseLong(uuidOrId);
            resolvedEvent = eventService.getEventById(id);
        }
        final SportsEvent targetEvent = resolvedEvent;

        SportsEventResponse eventResponse = toEventResponse(targetEvent);

        List<SportsEventResponse> siblingCategories = Collections.emptyList();
        if (targetEvent.getTournament() != null && targetEvent.getSport() != null) {
            final Long sportId = targetEvent.getSport().getId();
            try {
                SportsTournament tournament = tournamentService.getTournamentById(targetEvent.getTournament().getId());
                if (tournament != null && tournament.getSportsEvents() != null) {
                    siblingCategories = tournament.getSportsEvents().stream()
                            .filter(ev -> ev.getSport() != null && sportId.equals(ev.getSport().getId()))
                            .map(this::toEventResponse)
                            .toList();
                }
            } catch (Exception ignored) {}
        }

        return ResponseEntity.ok(SportsEventRegistrationDetailsResponse.builder()
                .event(eventResponse)
                .categories(eventResponse.getCategories())
                .siblingCategories(siblingCategories)
                .build());
    }

    @GetMapping({"/events/{eventId}/confirmed-count", "/tournaments/{eventId}/confirmed-count"})
    public ResponseEntity<Long> getConfirmedCount(
            @PathVariable Long eventId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        return ResponseEntity.ok(eventService.getConfirmedRegistrationCount(eventId));
    }

    @PutMapping({"/events/{id}/committee", "/tournaments/{id}/committee"})
    @Transactional
    public ResponseEntity<SportsEventResponse> updateCommittee(
            @PathVariable Long id,
            @RequestBody List<Long> committeeIds,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Updating dispute committee eventId={}", id);
        return ResponseEntity.ok(toEventResponse(eventService.updateDisputeCommittee(id, committeeIds)));
    }

    @GetMapping({"/event-list-map", "/tournament-list-map"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<Map<String, Object>>> getTournamentMap(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN, VIEW_SPORTS_MENU);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(eventService.getEventMap(ctx.scopeCommunityId(communityId)));
    }

    @GetMapping({"/events/open", "/tournaments/open"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsEventResponse>> getOpenTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        Long targetCommunityId = ctx.scopeCommunityId(communityId);
        if (targetCommunityId == null) {
            return ResponseEntity.ok(Collections.emptyList());
        }
        return ResponseEntity.ok(toEnrichedEventList(eventService.getOpenEvents(targetCommunityId)));
    }

    @GetMapping({"/events/open-all", "/tournaments/open-all"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsEventResponse>> getAllOpenTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (!ctx.superAdmin()) {
            if (ctx.communityId() == null) {
                return ResponseEntity.ok(Collections.emptyList());
            }
            return ResponseEntity.ok(toEnrichedEventList(eventService.getOpenEvents(ctx.communityId())));
        }
        return ResponseEntity.ok(toEnrichedEventList(eventService.getAllOpenEvents()));
    }

    @GetMapping({"/events/closed", "/tournaments/closed"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsEventResponse>> getClosedTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (!ctx.superAdmin()) {
            if (ctx.communityId() == null) {
                return ResponseEntity.ok(Collections.emptyList());
            }
            return ResponseEntity.ok(toEnrichedEventList(eventService.getClosedEvents(ctx.communityId())));
        }
        return ResponseEntity.ok(toEnrichedEventList(eventService.getClosedEvents()));
    }

    @GetMapping({"/events/completed", "/tournaments/completed"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsEventResponse>> getCompletedTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (!ctx.superAdmin()) {
            if (ctx.communityId() == null) {
                return ResponseEntity.ok(Collections.emptyList());
            }
            return ResponseEntity.ok(toEnrichedEventList(eventService.getCompletedEvents(ctx.communityId())));
        }
        return ResponseEntity.ok(toEnrichedEventList(eventService.getCompletedEvents()));
    }

    @GetMapping({"/events/mine", "/tournaments/mine"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsEventResponse>> getMyTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(toEnrichedEventList(eventService.getMyEvents(ctx.userId())));
    }

    @GetMapping({"/events/all", "/tournaments/all", "/tournaments"})
    @Transactional(readOnly = true)
    public ResponseEntity<PagedResponse<SportsEventResponse>> getAllTournaments(
            @RequestParam(required = false) String sport,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        int safeSize = Math.min(Math.max(size, 1), 200);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), safeSize, Sort.by("eventDateStart").descending());
        Page<SportsEvent> eventPage;
        if (!ctx.superAdmin()) {
            if (ctx.communityId() == null) {
                return ResponseEntity.ok(PagedResponse.empty());
            }
            eventPage = eventService.getCommunityEvents(ctx.communityId(), pageable);
        } else {
            eventPage = eventService.getAllEvents(pageable);
        }
        List<SportsEventResponse> enriched = toEnrichedEventList(eventPage.getContent());
        return ResponseEntity.ok(new PagedResponse<>(
                enriched,
                eventPage.getNumber(),
                eventPage.getSize(),
                eventPage.getTotalElements(),
                eventPage.getTotalPages()
        ));
    }

    @GetMapping({"/events/community", "/tournaments/community"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsEventResponse>> getCommunityTournaments(
            @RequestParam(required = false, defaultValue = "false") boolean includeInactive,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        Long targetCommunityId = ctx.scopeCommunityId(communityId);
        if (!ctx.superAdmin() && (targetCommunityId == null || !targetCommunityId.equals(communityId))) {
            throw new UnauthorizedActionException("You can only access your own community's tournaments.");
        }
        List<SportsEvent> events = includeInactive
                ? eventService.getCommunityEventsIncludingInactive(targetCommunityId)
                : eventService.getCommunityEvents(targetCommunityId);
        return ResponseEntity.ok(toEnrichedEventList(events));
    }

    @GetMapping("/community-residents/{residentId}/family-members")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsCommunityFamilyMemberResponse>> getCommunityResidentFamilyMembers(
            @PathVariable Long residentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        AppUser resident = appUserRepository.findById(residentId)
                .orElseThrow(() -> new ResourceNotFoundException("User", residentId));
        Long residentCommunityId = resident.getCommunity() != null ? resident.getCommunity().getId() : null;
        if (!ctx.superAdmin() && (ctx.communityId() == null || !ctx.communityId().equals(residentCommunityId))) {
            throw new UnauthorizedActionException("You can only view family choices for residents in your community.");
        }
        List<SportsCommunityFamilyMemberResponse> members = familyMemberRepository
                .findByUserIdOrderByCreatedAtAsc(residentId).stream()
                .filter(member -> member.getStatus() == null || "ACTIVE".equalsIgnoreCase(member.getStatus()))
                .map(member -> new SportsCommunityFamilyMemberResponse(
                        member.getId(), member.getName(), member.getRelation(), member.getAge(), member.getGender(), member.getDob()))
                .toList();
        return ResponseEntity.ok(members);
    }

    private boolean isSportsAdminOrAdmin(UserPrincipal principal) {
        if (principal == null) return false;
        AppUser user = loggedInUserService.resolve(principal);
        if (user == null) return false;
        return user.hasRole(ROLE_SUPER_ADMIN)
                || user.hasRole(ROLE_ADMIN)
                || user.hasRole(ROLE_COMMUNITY_ADMIN)
                || user.hasRole(ROLE_SPORTS_ADMIN)
                || permissionCheckService.hasAnyPermission(principal, CREATE_EDIT_EVENT_REGISTRATIONS, CREATE_EDIT_SPORTS_MAIN);
    }

    @PostMapping("/register")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> register(
            @Valid @RequestBody RegistrationRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        log.info("Registering user for event eventId={}", req.getEventId());
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (req.getFamilyMemberId() != null && familyMemberRepository
                .findByIdAndUserId(req.getFamilyMemberId(), ctx.userId()).isEmpty()) {
            throw new UnauthorizedActionException("Use Register Others to register a different resident's family member.");
        }
        boolean admin = isSportsAdminOrAdmin(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(toRegistrationResponse(eventService.registerUser(req, ctx.userId(), admin)));
    }

    @PostMapping("/register-others")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> registerOthers(
            @Valid @RequestBody RegistrationRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean admin = isSportsAdminOrAdmin(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(toRegistrationResponse(eventService.registerOthers(req, ctx.userId(), admin)));
    }

    @PostMapping("/register-team")
    @Transactional
    public ResponseEntity<List<SportsRegistrationResponse>> registerTeam(
            @Valid @RequestBody TeamRegistrationRequest teamReq,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        log.info("Registering team '{}' for event eventId={} with {} members",
                teamReq.getTeamName(), teamReq.getEventId(), teamReq.getMemberUserIds().size());
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean admin = isSportsAdminOrAdmin(principal);
        List<SportsEventRegistration> registrations = eventService.registerTeam(teamReq, ctx.userId(), admin);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(registrations.stream().map(this::toRegistrationResponse).toList());
    }

    @DeleteMapping("/register/{registrationId}")
    public ResponseEntity<Void> withdraw(@PathVariable Long registrationId,
                                         @RequestParam(required = false) String reason,
                                         @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        log.info("Withdrawing registration registrationId={}", registrationId);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean admin = isSportsAdminOrAdmin(principal);
        eventService.withdraw(registrationId, ctx.userId(), admin, reason);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/unregister-multi")
    public ResponseEntity<SportsMultiUnregisterResponse> batchWithdraw(
            @RequestBody SportsMultiUnregisterRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        log.info("Batch withdrawing registrations count={}", req.getRegistrationIds() != null ? req.getRegistrationIds().size() : 0);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean admin = isSportsAdminOrAdmin(principal);
        return ResponseEntity.ok(eventService.batchWithdraw(req.getRegistrationIds(), ctx.userId(), admin, req.getReason()));
    }

    @PostMapping("/register-multi")
    public ResponseEntity<SportsMultiRegisterResponse> batchRegister(
            @RequestBody SportsMultiRegisterRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        log.info("Batch registering count={}", req.getRegistrations() != null ? req.getRegistrations().size() : 0);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean admin = isSportsAdminOrAdmin(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(eventService.batchRegister(req.getRegistrations(), ctx.userId(), admin));
    }

    @GetMapping("/events/{eventId}/registration-status")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsRegistrationResponse>> getMyRegistrationStatus(
            @PathVariable Long eventId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(eventService.getMyRegistrationsForEvent(eventId, ctx.userId()).stream()
                .map(this::toRegistrationResponse).toList());
    }

    @PostMapping({"/events/{eventId}/registrations/import", "/tournaments/{eventId}/registrations/import"})
    public ResponseEntity<SportsEventCsvImportService.ImportResult> importRegistrations(
            @PathVariable Long eventId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN, CREATE_EDIT_EVENT_REGISTRATIONS);
        log.info("Importing registrations from CSV eventId={}", eventId);
        SportsEventCsvImportService.ImportResult result = csvImportService.importRegistrations(eventId, file);
        return ResponseEntity.ok(result);
    }

    @GetMapping({"/events/{eventId}/registrations", "/tournaments/{eventId}/registrations"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsRegistrationResponse>> getTournamentRegistrations(
            @PathVariable Long eventId,
            @RequestParam(required = false, defaultValue = "false") boolean latestOnly,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        List<SportsEventRegistration> regs = latestOnly
                ? eventService.getEventRegistrations(eventId, true)
                : eventService.getEventRegistrations(eventId);
        Map<Long, List<com.manacommunity.api.user.model.FamilyMember>> familyByUserId = loadFamilyMembersByUserId(regs);
        return ResponseEntity.ok(regs.stream()
                .map(r -> toRegistrationResponse(r, false, familyByUserId)).toList());
    }

    @GetMapping({"/tournaments/{tournamentId}/all-registrations", "/events/registrations/batch"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsRegistrationResponse>> getAllTournamentRegistrations(
            @PathVariable(required = false) Long tournamentId,
            @RequestParam(required = false) List<Long> eventIds,
            @RequestParam(required = false) Long participantUserId,
            @RequestParam(required = false, defaultValue = "false") boolean summary,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        List<SportsEventRegistration> regs;
        if (eventIds != null && !eventIds.isEmpty()) {
            regs = eventService.getRegistrationsForEventIds(eventIds, participantUserId);
        } else if (tournamentId != null) {
            regs = eventService.getTournamentAllRegistrations(tournamentId, participantUserId);
        } else {
            regs = java.util.Collections.emptyList();
        }
        Map<Long, List<com.manacommunity.api.user.model.FamilyMember>> familyByUserId = loadFamilyMembersByUserId(regs);
        return ResponseEntity.ok(regs.stream()
                .map(r -> toRegistrationResponse(r, summary, familyByUserId))
                .toList());
    }

    @GetMapping({"/events/{eventId}/registrations/{registrationId}/history", "/tournaments/{eventId}/registrations/{registrationId}/history"})
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsRegistrationResponse>> getRegistrationHistory(
            @PathVariable Long eventId,
            @PathVariable Long registrationId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        return ResponseEntity.ok(eventService.getRegistrationHistory(eventId, registrationId).stream()
                .map(this::toRegistrationResponse).toList());
    }

    @GetMapping("/registrations/mine")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsRegistrationResponse>> getMyRegistrations(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(eventService.getUserRegistrations(ctx.userId()).stream()
                .map(this::toRegistrationResponse).toList());
    }

    @PutMapping("/registrations/{id}/confirm")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> confirmRegistration(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_EVENT_REGISTRATIONS);
        log.info("Confirming registration id={}", id);
        return ResponseEntity.ok(toRegistrationResponse(eventService.confirmRegistration(id)));
    }

    @PatchMapping("/registrations/{id}/seed")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> setRegistrationSeed(
            @PathVariable Long id,
            @RequestParam(required = false) Integer seed,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_EVENT_REGISTRATIONS);
        log.info("Setting registration seed id={} seed={}", id, seed);
        return ResponseEntity.ok(toRegistrationResponse(eventService.setRegistrationSeed(id, seed)));
    }

    @PutMapping("/registrations/{id}/reject")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> rejectRegistration(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_EVENT_REGISTRATIONS);
        log.info("Rejecting registration id={}", id);
        return ResponseEntity.ok(toRegistrationResponse(eventService.rejectRegistration(id, reason)));
    }

    @PutMapping("/registrations/{id}/nominate")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> nominateCaptain(
            @PathVariable Long id,
            @RequestParam boolean nominate,
            @RequestParam(required = false) String teamName,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS, CREATE_EDIT_PLAYER_POOL, CREATE_EDIT_TEAMS_DASHBOARD);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean isAdmin = permissionCheckService.hasAnyPermission(principal, CREATE_EDIT_PLAYER_POOL, CREATE_EDIT_TEAMS_DASHBOARD);
        log.info("Nominating captain registrationId={} nominate={} userId={} isAdmin={}", id, nominate, ctx.userId(), isAdmin);
        return ResponseEntity.ok(toRegistrationResponse(eventService.nominateCaptain(id, ctx.userId(), isAdmin, nominate, teamName)));
    }

    @PutMapping("/registrations/{id}/confirm-captain")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> confirmCaptain(
            @PathVariable Long id,
            @RequestParam boolean confirm,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_PLAYER_POOL, CREATE_EDIT_TEAMS_DASHBOARD);
        log.info("Confirming captain registrationId={} confirm={}", id, confirm);
        return ResponseEntity.ok(toRegistrationResponse(eventService.confirmCaptain(id, confirm)));
    }

    @PutMapping("/registrations/{id}/partner-confirm")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> respondToPartnerInvitation(
            @PathVariable Long id,
            @RequestParam boolean accept,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        log.info("Responding to partner invitation registrationId={} accept={}", id, accept);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(toRegistrationResponse(eventService.respondToPartnerInvitation(id, ctx.userId(), accept, reason)));
    }

    @PutMapping("/registrations/{id}/nominate-partner")
    @Transactional
    public ResponseEntity<SportsRegistrationResponse> nominatePartner(
            @PathVariable Long id,
            @RequestParam(required = false) Long partnerUserId,
            @RequestParam(required = false) Long partnerFamilyMemberId,
            @RequestParam(required = false) Boolean autoConfirm,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        boolean isAdmin = permissionCheckService.hasAnyPermission(principal, CREATE_EDIT_EVENT_REGISTRATIONS, CREATE_EDIT_SPORTS_MAIN);
        return ResponseEntity.ok(toRegistrationResponse(eventService.nominatePartner(id, ctx.userId(), partnerUserId, partnerFamilyMemberId, isAdmin, autoConfirm)));
    }

    @GetMapping("/registrations/partner-invitations")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsRegistrationResponse>> getPartnerInvitations(
            @RequestParam(required = false) SportsEventRegistration.PartnerConfirmationStatus status,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(eventService.getPartnerInvitations(ctx.userId(), status).stream()
                .map(this::toRegistrationResponse).toList());
    }

    // ── Mappers ──────────────────────────────────────────────────────────────

    private Map<Long, Integer> batchCountActiveByEventIds(List<SportsEvent> events) {
        if (events == null || events.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> eventIds = events.stream()
                .map(SportsEvent::getId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (eventIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Integer> counts = new java.util.HashMap<>();
        List<Object[]> rows = registrationRepo.countActiveByEventIdIn(eventIds);
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof Number idNum && row[1] instanceof Number cntNum) {
                    counts.put(idNum.longValue(), cntNum.intValue());
                }
            }
        }
        return counts;
    }

    private SportsEventResponse toEnrichedEventResponse(SportsEvent e) {
        SportsEventResponse resp = toEventResponse(e);
        if (resp != null) {
            phaseService.enrichEventResponses(List.of(resp));
        }
        return resp;
    }

    private List<SportsEventResponse> toEnrichedEventList(List<SportsEvent> events) {
        if (events == null || events.isEmpty()) return List.of();
        Map<Long, Integer> activeCounts = batchCountActiveByEventIds(events);
        List<SportsEventResponse> list = events.stream()
                .map(e -> toEventResponse(e, e.getId() != null ? activeCounts.getOrDefault(e.getId(), 0) : 0, false))
                .toList();
        phaseService.enrichEventResponses(list);
        return list;
    }

    private SportsTournamentResponse toTournamentResponse(SportsTournament t) {
        List<SponsorDto> sponsorDtos = t.getSponsors() != null
                ? t.getSponsors().stream().map(s -> {
                    SponsorDto dto = new SponsorDto();
                    dto.setCategory(s.getCategory());
                    dto.setName(s.getName());
                    dto.setUrl(s.getUrl());
                    return dto;
                }).toList()
                : List.of();

        List<SportsEvent> events = t.getSportsEvents() != null ? t.getSportsEvents() : List.of();
        Map<Long, Integer> activeCounts = batchCountActiveByEventIds(events);
        List<SportsEventResponse> eventResponses = events.stream()
                .map(e -> toEventResponse(e, e.getId() != null ? activeCounts.getOrDefault(e.getId(), 0) : 0, true))
                .toList();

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
                .sportsEvents(eventResponses)
                .createdAt(t.getCreatedAt())
                .updatedAt(t.getUpdatedAt())
                .build();
    }

    private SportsEventResponse toEventResponse(SportsEvent e) {
        return toEventResponse(e, null, false);
    }

    private SportsEventResponse toEventResponse(SportsEvent e, Integer precomputedCount, boolean nestedInTournament) {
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
        if (!nestedInTournament && e.getCommunity() != null) {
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
                    .address(nestedInTournament ? null : e.getVenue().getAddress())
                    .city(nestedInTournament ? null : e.getVenue().getCity())
                    .area(nestedInTournament ? null : e.getVenue().getArea())
                    .build();
        }

        SportsEventResponse.CreatedByRef createdByRef = null;
        if (!nestedInTournament && e.getCreatedBy() != null) {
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
                        .description(nestedInTournament ? null : c.getDescription())
                        .minAge(c.getMinAge())
                        .maxAge(c.getMaxAge())
                        .gender(c.getGender())
                        .type(c.getType())
                        .build()).toList()
                : List.of();

        List<SponsorDto> sponsorDtos = !nestedInTournament && e.getSponsors() != null
                ? e.getSponsors().stream().map(s -> {
                    SponsorDto dto = new SponsorDto();
                    dto.setCategory(s.getCategory());
                    dto.setName(s.getName());
                    dto.setUrl(s.getUrl());
                    return dto;
                }).toList()
                : List.of();

        SportsEventResponse.TournamentRef tournamentRef = null;
        if (!nestedInTournament && e.getTournament() != null) {
            tournamentRef = SportsEventResponse.TournamentRef.builder()
                    .id(e.getTournament().getId())
                    .name(e.getTournament().getName())
                    .registrationStatus(e.getTournament().getRegistrationStatus() != null
                            ? e.getTournament().getRegistrationStatus().name() : null)
                    .build();
        }

        int registeredCount = precomputedCount != null
                ? precomputedCount
                : (e.getId() != null ? (int) registrationRepo.countActiveByEventId(e.getId()) : 0);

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
                .mandatoryMixedDoubles(e.getMandatoryMixedDoubles() != null ? e.getMandatoryMixedDoubles() : true)
                .allowHigherAgeCategory(e.getAllowHigherAgeCategory() != null ? e.getAllowHigherAgeCategory() : true)
                .allowMultipleCategories(e.getAllowMultipleCategories() != null ? e.getAllowMultipleCategories() : true)
                .sport(sportRef)
                .community(communityRef)
                .venue(venueRef)
                .createdBy(createdByRef)
                .eventDateStart(e.getEventDateStart() != null ? e.getEventDateStart() : (e.getTournament() != null ? e.getTournament().getEventDateStart() : null))
                .eventDateEnd(e.getEventDateEnd() != null ? e.getEventDateEnd() : (e.getTournament() != null ? e.getTournament().getEventDateEnd() : null))
                .registrationDateStart(e.getRegistrationDateStart() != null ? e.getRegistrationDateStart() : (e.getTournament() != null ? e.getTournament().getRegistrationDateStart() : null))
                .registrationDateEnd(e.getRegistrationDateEnd() != null ? e.getRegistrationDateEnd() : (e.getTournament() != null ? e.getTournament().getRegistrationDateEnd() : null))
                .maxParticipants(e.getMaxParticipants() != null ? e.getMaxParticipants() : (e.getTournament() != null ? e.getTournament().getMaxParticipants() : null))
                .registeredCount(registeredCount)
                .startTime(e.getStartTime() != null ? e.getStartTime() : (e.getTournament() != null ? e.getTournament().getStartTime() : null))
                .dueTime(e.getDueTime() != null ? e.getDueTime() : (e.getTournament() != null ? e.getTournament().getDueTime() : null))
                .status(e.getStatus() != null ? e.getStatus().name() : (e.getTournament() != null && e.getTournament().getRegistrationStatus() != null ? e.getTournament().getRegistrationStatus().name() : null))
                .auctionStatus(e.getAuctionStatus() != null ? e.getAuctionStatus().name() : null)
                .format(e.getFormat() != null ? e.getFormat().stream().map(Enum::name).toList() : List.of())
                .formats(e.getEventFormats() != null
                        ? e.getEventFormats().stream().map(f -> SportsEventResponse.FormatRef.builder()
                                .id(f.getId())
                                .format(f.getFormat() != null ? f.getFormat().name() : null)
                                .build()).toList()
                        : List.of())
                .tournamentType(e.getTournamentType() != null ? e.getTournamentType().name() : null)
                .categories(categoryRefs)
                .sponsors(sponsorDtos)
                .contactName(nestedInTournament ? null : (e.getContactName() != null ? e.getContactName() : (e.getTournament() != null ? e.getTournament().getContactName() : null)))
                .contactNumber(nestedInTournament ? null : (e.getContactNumber() != null ? e.getContactNumber() : (e.getTournament() != null ? e.getTournament().getContactNumber() : null)))
                .contactEmail(nestedInTournament ? null : (e.getContactEmail() != null ? e.getContactEmail() : (e.getTournament() != null ? e.getTournament().getContactEmail() : null)))
                .contacts(nestedInTournament ? List.of() : (e.getContacts() != null
                        ? e.getContacts().stream().map(c -> com.manacommunity.api.dto.ContactDto.builder()
                            .id(c.getId()).name(c.getName()).title(c.getTitle())
                            .number(c.getNumber()).email(c.getEmail()).build()).toList()
                        : java.util.List.of()))
                .otherContacts(nestedInTournament ? null : (e.getOtherContacts() != null ? e.getOtherContacts() : (e.getTournament() != null ? e.getTournament().getOtherContacts() : null)))
                .auctionEnabled(e.getAuctionEnabled())
                .captainNominationOpen(Boolean.TRUE.equals(e.getCaptainNominationOpen()))
                .bannerImage(nestedInTournament ? null : (e.getBannerImage() != null ? e.getBannerImage() : (e.getTournament() != null ? e.getTournament().getBannerImage() : null)))
                .tournamentLevel(e.getTournamentLevel())
                .description(nestedInTournament ? null : (e.getDescription() != null ? e.getDescription() : (e.getTournament() != null ? e.getTournament().getDescription() : null)))
                .disputeCommitteeIds(nestedInTournament ? List.of() : (e.getDisputeCommittee() != null
                        ? e.getDisputeCommittee().stream().map(u -> u.getId()).toList()
                        : List.of()))
                .tournament(tournamentRef)
                .createdAt(e.getCreatedAt())
                .updatedAt(e.getUpdatedAt())
                .build();
    }

    private Map<Long, List<com.manacommunity.api.user.model.FamilyMember>> loadFamilyMembersByUserId(
            List<SportsEventRegistration> regs) {
        if (regs == null || regs.isEmpty() || familyMemberRepository == null) {
            return Collections.emptyMap();
        }
        java.util.Set<Long> userIds = regs.stream()
                .filter(r -> r != null && r.getFamilyMember() == null && r.getUser() != null && r.getUser().getId() != null)
                .map(r -> r.getUser().getId())
                .collect(java.util.stream.Collectors.toSet());
        if (userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return familyMemberRepository.findByUserIdIn(userIds).stream()
                .filter(fm -> fm.getUser() != null && fm.getUser().getId() != null)
                .collect(java.util.stream.Collectors.groupingBy(fm -> fm.getUser().getId()));
    }

    private SportsRegistrationResponse toRegistrationResponse(SportsEventRegistration r) {
        return toRegistrationResponse(r, false, Collections.emptyMap());
    }

    private SportsRegistrationResponse toSummaryRegistrationResponse(SportsEventRegistration r) {
        return toRegistrationResponse(r, true, Collections.emptyMap());
    }

    private SportsRegistrationResponse toRegistrationResponse(SportsEventRegistration r, boolean summaryOnly) {
        return toRegistrationResponse(r, summaryOnly, Collections.emptyMap());
    }

    private SportsRegistrationResponse toRegistrationResponse(
            SportsEventRegistration r,
            boolean summaryOnly,
            Map<Long, List<com.manacommunity.api.user.model.FamilyMember>> familyByUserId) {
        SportsRegistrationResponse.EventRef eventRef = null;
        if (r.getEvent() != null) {
            SportsEvent ev = r.getEvent();
            SportsTournament tourney = ev.getTournament();
            SportsRegistrationResponse.SportRef sportRef = null;
            if (ev.getSport() != null) {
                sportRef = SportsRegistrationResponse.SportRef.builder()
                        .id(ev.getSport().getId())
                        .name(ev.getSport().getName())
                        .build();
            }

            if (summaryOnly) {
                eventRef = SportsRegistrationResponse.EventRef.builder()
                        .id(ev.getId())
                        .name(ev.getName())
                        .sport(sportRef)
                        .build();
            } else {
                String evStatusStr = ev.getStatus() != null ? ev.getStatus().name() : null;
                String tourneyStatusStr = (tourney != null && tourney.getRegistrationStatus() != null)
                        ? tourney.getRegistrationStatus().name() : null;
                String effectiveStatus = evStatusStr != null ? evStatusStr : tourneyStatusStr;

                java.time.LocalDate regEnd = ev.getRegistrationDateEnd() != null ? ev.getRegistrationDateEnd()
                        : (tourney != null ? tourney.getRegistrationDateEnd() : null);
                java.time.LocalDate evStart = ev.getEventDateStart() != null ? ev.getEventDateStart()
                        : (tourney != null ? tourney.getEventDateStart() : null);

                boolean isEventOpen = (ev.getActive() == null || ev.getActive())
                        && (ev.getStatus() == null || ev.getStatus() == com.manacommunity.api.sports.model.SportsEventStatus.REGISTRATION_OPEN)
                        && (tourney == null || tourney.getRegistrationStatus() == null || tourney.getRegistrationStatus() == com.manacommunity.api.sports.model.SportsEventStatus.REGISTRATION_OPEN)
                        && (regEnd == null || !java.time.LocalDate.now().isAfter(regEnd))
                        && (evStart == null || java.time.LocalDate.now().isBefore(evStart));

                eventRef = SportsRegistrationResponse.EventRef.builder()
                        .id(ev.getId())
                        .name(ev.getName())
                        .eventDateStart(evStart != null ? evStart.toString() : null)
                        .eventDateEnd(ev.getEventDateEnd() != null ? ev.getEventDateEnd().toString() : (tourney != null && tourney.getEventDateEnd() != null ? tourney.getEventDateEnd().toString() : null))
                        .registrationDateEnd(regEnd != null ? regEnd.toString() : null)
                        .status(evStatusStr)
                        .registrationStatus(effectiveStatus)
                        .tournamentStatus(tourneyStatusStr)
                        .isRegistrationOpen(isEventOpen)
                        .sport(sportRef)
                        .build();
            }
        }

        SportsRegistrationResponse.UserRef userRef = null;
        if (r.getUser() != null) {
            userRef = SportsRegistrationResponse.UserRef.builder()
                    .id(r.getUser().getId())
                    .fullName(r.getUser().getFullName())
                    .name(r.getUser().getFullName())
                    .email(summaryOnly ? null : r.getUser().getEmail())
                    .phone(summaryOnly ? null : r.getUser().getPhone())
                    .flatNo(summaryOnly ? null : com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                            r.getUser().getBlock(), r.getUser().getFlatNo()))
                    .profilePicUrl(com.manacommunity.api.sports.util.AuctionPlayerPhoto.sanitizePhotoUrl(r.getUser().getProfilePicUrl()))
                    .build();
        }

        SportsRegistrationResponse.CategoryRef categoryRef = null;
        if (r.getCategory() != null) {
            categoryRef = SportsRegistrationResponse.CategoryRef.builder()
                    .id(r.getCategory().getId())
                    .name(r.getCategory().getName())
                    .categoryType(r.getCategory().getCategory_type())
                    .minAge(r.getCategory().getMinAge())
                    .maxAge(r.getCategory().getMaxAge())
                    .gender(r.getCategory().getGender())
                    .build();
        }

        SportsRegistrationResponse.UserRef partnerRef = null;
        if (r.getPartner() != null) {
            partnerRef = SportsRegistrationResponse.UserRef.builder()
                    .id(r.getPartner().getId())
                    .fullName(r.getPartner().getFullName())
                    .name(r.getPartner().getFullName())
                    .email(summaryOnly ? null : r.getPartner().getEmail())
                    .phone(summaryOnly ? null : r.getPartner().getPhone())
                    .flatNo(summaryOnly ? null : com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                            r.getPartner().getBlock(), r.getPartner().getFlatNo()))
                    .build();
        }

        SportsRegistrationResponse.FamilyMemberRef familyMemberRef = null;
        if (r.getFamilyMember() != null) {
            String fmAvatar = r.getFamilyMember().getAvatar();
            familyMemberRef = SportsRegistrationResponse.FamilyMemberRef.builder()
                    .id(r.getFamilyMember().getId())
                    .name(r.getFamilyMember().getName())
                    .relation(r.getFamilyMember().getRelation())
                    .gender(r.getFamilyMember().getGender())
                    .age(r.getFamilyMember().getAge())
                    .avatar(fmAvatar)
                    .photoUrl(com.manacommunity.api.sports.util.AuctionPlayerPhoto.sanitizePhotoUrl(fmAvatar))
                    .build();
        }

        SportsRegistrationResponse.FamilyMemberRef partnerFamilyMemberRef = null;
        if (r.getPartnerFamilyMember() != null) {
            partnerFamilyMemberRef = SportsRegistrationResponse.FamilyMemberRef.builder()
                    .id(r.getPartnerFamilyMember().getId())
                    .name(r.getPartnerFamilyMember().getName())
                    .relation(r.getPartnerFamilyMember().getRelation())
                    .gender(r.getPartnerFamilyMember().getGender())
                    .age(r.getPartnerFamilyMember().getAge())
                    .build();
        }

        SportsRegistrationResponse.FormatRef formatRef = null;
        if (r.getEventFormat() != null) {
            formatRef = SportsRegistrationResponse.FormatRef.builder()
                    .id(r.getEventFormat().getId())
                    .format(r.getEventFormat().getFormat() != null ? r.getEventFormat().getFormat().name() : null)
                    .build();
        }

        Long familyMemberId = r.getFamilyMember() != null ? r.getFamilyMember().getId() : null;
        Long partnerUserId = r.getPartner() != null ? r.getPartner().getId()
                : (r.getPartnerFamilyMember() != null && r.getPartnerFamilyMember().getUser() != null ? r.getPartnerFamilyMember().getUser().getId() : null);
        Long partnerFamilyMemberId = r.getPartnerFamilyMember() != null ? r.getPartnerFamilyMember().getId() : null;

        String resolvedPlayerName = (r.getFamilyMember() != null && r.getFamilyMember().getName() != null && !r.getFamilyMember().getName().isBlank())
                ? r.getFamilyMember().getName()
                : r.getPlayerName();
        String resolvedRelation = (r.getFamilyMember() != null && r.getFamilyMember().getRelation() != null && !r.getFamilyMember().getRelation().isBlank())
                ? r.getFamilyMember().getRelation()
                : r.getRelation();
        Integer resolvedAge = (r.getFamilyMember() != null && r.getFamilyMember().getAge() != null)
                ? r.getFamilyMember().getAge()
                : r.getAge();

        String partnerName = null;
        String partnerPhone = null;
        String partnerFlatNumber = null;
        String partnerEmail = null;
        String partnerRelation = null;
        Integer partnerAge = null;
        String partnerGender = null;

        if (r.getPartnerFamilyMember() != null) {
            partnerName = r.getPartnerFamilyMember().getName();
            partnerRelation = r.getPartnerFamilyMember().getRelation();
            partnerAge = r.getPartnerFamilyMember().getAge();
            partnerGender = r.getPartnerFamilyMember().getGender();
            if (!summaryOnly) {
                partnerPhone = r.getPartnerFamilyMember().getPhone();
                partnerEmail = r.getPartnerFamilyMember().getEmail();
                if (r.getPartnerFamilyMember().getUser() != null) {
                    if (partnerPhone == null || partnerPhone.isBlank()) {
                        partnerPhone = r.getPartnerFamilyMember().getUser().getPhone();
                    }
                    if (partnerEmail == null || partnerEmail.isBlank()) {
                        partnerEmail = r.getPartnerFamilyMember().getUser().getEmail();
                    }
                    partnerFlatNumber = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                            r.getPartnerFamilyMember().getUser().getBlock(),
                            r.getPartnerFamilyMember().getUser().getFlatNo());
                }
            }
        } else if (r.getPartner() != null) {
            partnerName = r.getPartner().getFullName();
            if (!summaryOnly) {
                partnerPhone = r.getPartner().getPhone();
                partnerFlatNumber = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        r.getPartner().getBlock(),
                        r.getPartner().getFlatNo());
                partnerEmail = r.getPartner().getEmail();
            }
        }
        if (!summaryOnly) {
            if (partnerPhone == null && r.getPartner() != null) {
                partnerPhone = r.getPartner().getPhone();
            }
            if (partnerFlatNumber == null && r.getPartner() != null) {
                partnerFlatNumber = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        r.getPartner().getBlock(),
                        r.getPartner().getFlatNo());
            }
            if (partnerEmail == null && r.getPartner() != null) {
                partnerEmail = r.getPartner().getEmail();
            }
        }

        String formattedFlat = summaryOnly ? null : (r.getUser() != null
                ? com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        r.getUser().getBlock(),
                        r.getFlatNumber() != null && !r.getFlatNumber().isBlank() ? r.getFlatNumber() : r.getUser().getFlatNo())
                : com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(null, r.getFlatNumber()));

        String resolvedProfilePicUrl = null;
        if (r.getFamilyMember() != null) {
            resolvedProfilePicUrl = com.manacommunity.api.sports.util.AuctionPlayerPhoto.sanitizePhotoUrl(
                    r.getFamilyMember().getAvatar());
        } else if (r.getUser() != null) {
            List<com.manacommunity.api.user.model.FamilyMember> userFamily =
                    (familyByUserId != null && r.getUser().getId() != null)
                            ? familyByUserId.getOrDefault(r.getUser().getId(), List.of())
                            : List.of();
            resolvedProfilePicUrl = com.manacommunity.api.sports.util.AuctionPlayerPhoto.urlFor(
                    r.getUser(), userFamily, resolvedPlayerName);
        }

        return SportsRegistrationResponse.builder()
                .id(r.getId())
                .event(eventRef)
                .user(userRef)
                .category(categoryRef)
                .formatId(r.getEventFormat() != null ? r.getEventFormat().getId() : null)
                .matchType(r.getMatchType() != null ? r.getMatchType().name() : null)
                .format(formatRef)
                .partner(partnerRef)
                .partnerFamilyMember(partnerFamilyMemberRef)
                .familyMember(familyMemberRef)
                .familyMemberId(familyMemberId)
                .partnerUserId(partnerUserId)
                .partnerFamilyMemberId(partnerFamilyMemberId)
                .partnerName(partnerName)
                .partnerPhone(partnerPhone)
                .partnerFlatNumber(partnerFlatNumber)
                .partnerEmail(partnerEmail)
                .partnerRelation(partnerRelation)
                .partnerAge(partnerAge)
                .partnerGender(partnerGender)
                .status(r.getStatus() != null ? r.getStatus().name() : null)
                .playerName(resolvedPlayerName)
                .email(summaryOnly ? null : r.getEmail())
                .relation(resolvedRelation)
                .flatNumber(formattedFlat)
                .age(resolvedAge)
                .role(r.getRole())
                .profilePicUrl(resolvedProfilePicUrl)
                .captainNomination(r.getCaptainNomination())
                .captainConfirmation(r.getCaptainConfirmation())
                .proposedTeamName(r.getProposedTeamName())
                .teamLogoUrl(r.getTeamLogoUrl())
                .teamLogoEmoji(r.getTeamLogoEmoji())
                .partnerConfirmationStatus(r.getPartnerConfirmationStatus() != null ? r.getPartnerConfirmationStatus().name() : null)
                .partnerConfirmedAt(r.getPartnerConfirmedAt())
                .partnerDeclineReason(r.getPartnerDeclineReason())
                .lookingForPartner(Boolean.TRUE.equals(r.getLookingForPartner()))
                .cricHeroesUrl(summaryOnly ? null : r.getCricheroesUrl())
                .cricHeroesId(summaryOnly ? null : r.getCricheroesId())
                .verifiedAt(r.getVerifiedAt())
                .seed(r.getSeed())
                .registrationSource(r.getRegistrationSource() != null ? r.getRegistrationSource().name() : null)
                .phone(summaryOnly ? null : r.getPhone())
                .externalResponseId(summaryOnly ? null : r.getExternalResponseId())
                .isExternalGuest(r.getIsExternalGuest())
                .registeredAt(r.getRegisteredAt())
                .updatedAt(r.getUpdatedAt())
                .build();
    }

    private SportsMetaResponse toSportsMetaResponse(SportsMeta sport) {
        return new SportsMetaResponse(
                sport.getId(),
                sport.getName(),
                sport.getIcon(),
                sport.getIconUrl(),
                sport.getCommunityId(),
                sport.getFormats(),
                sport.getActive()
        );
    }
}
