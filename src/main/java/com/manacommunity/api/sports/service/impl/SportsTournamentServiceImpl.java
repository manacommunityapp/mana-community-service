package com.manacommunity.api.sports.service.impl;
import com.manacommunity.api.dto.SponsorDto;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Contact;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventSponsor;
import com.manacommunity.api.sports.model.SportsEventStatus;
import com.manacommunity.api.sports.model.SportsTournament;


import com.manacommunity.api.sports.dto.SportsTournamentRequest;
import com.manacommunity.api.model.*;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.ContactRepository;
import com.manacommunity.api.dto.ContactDto;
import com.manacommunity.api.sports.email.SportsTournamentStatusChangedEvent;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.service.SportsTournamentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.ArrayList;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsTournamentServiceImpl implements SportsTournamentService {

    private final SportsTournamentRepository tournamentRepo;
    private final SportsEventRepository eventRepo;
    private final SportsEventRegistrationRepository regRepo;
    private final CommunityRepository communityRepo;
    private final ContactRepository contactRepository;
    private final NotificationManagementService notificationService;
    private final ApplicationEventPublisher eventPublisher;

    private List<Contact> resolveContacts(List<ContactDto> dtos) {
        if (dtos == null || dtos.isEmpty()) return new ArrayList<>();
        return dtos.stream().map(dto -> {
            if (dto.getId() != null) {
                return contactRepository.findById(dto.getId())
                        .orElseGet(() -> contactRepository.save(Contact.builder()
                                .name(dto.getName()).title(dto.getTitle())
                                .number(dto.getNumber()).email(dto.getEmail()).build()));
            }
            return contactRepository.findByNameAndNumberAndEmail(dto.getName(), dto.getNumber(), dto.getEmail())
                    .orElseGet(() -> contactRepository.save(Contact.builder()
                            .name(dto.getName()).title(dto.getTitle())
                            .number(dto.getNumber()).email(dto.getEmail()).build()));
        }).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsTournament> getAllTournaments() {
        return tournamentRepo.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsTournament> getCommunityTournaments(Long communityId) {
        return tournamentRepo.findByEventCommunityIdOrderByCreatedAtDesc(communityId);
    }

    @Override
    @Transactional(readOnly = true)
    public SportsTournament getTournamentById(Long id) {
        return tournamentRepo.findById(id)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsTournament", id));
    }

    @Override
    @Transactional
    public void deleteTournament(Long id) {
        log.info("Deleting tournament id={}", id);
        SportsTournament tournament = tournamentRepo.findById(id).orElse(null);
        if (tournament == null) {
            return; // already gone — treat delete as idempotent
        }

        List<SportsEvent> events = eventRepo.findByTournamentId(id);
        long activeRegs = events.stream()
                .mapToLong(ev -> regRepo.countActiveByEventId(ev.getId()))
                .sum();
        if (activeRegs > 0) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "Cannot delete tournament id=" + id + " because " + activeRegs
                    + " active registration(s) exist across its events. Please close the tournament instead.");
        }

        // Disassociate the sports events instead of deleting them: null out the
        // FK on each event so the tournament can be removed without cascade-
        // deleting events (which own registrations/matches and would block the
        // delete). The events survive, just unlinked from any tournament.
        for (SportsEvent ev : events) {
            ev.setTournament(null);
        }
        eventRepo.saveAll(events);

        // Keep the in-memory collection consistent so JPA doesn't re-link on flush.
        if (tournament.getSportsEvents() != null) {
            tournament.getSportsEvents().clear();
        }

        tournamentRepo.delete(tournament);
    }

    @Override
    @Transactional
    public SportsTournament saveTournamentRecord(SportsTournamentRequest req, Boolean allowAdminChat) {
        log.info("Creating tournament name={} communityId={}", req.getName(), req.getCommunityId());
        // Create/resolve path: reuse an existing SportsTournament only if one is already
        // linked to a selected event, otherwise start a fresh record.
        SportsTournament tournament = null;
        if (req.getSportsEventIds() != null && !req.getSportsEventIds().isEmpty()) {
            for (Long eventId : req.getSportsEventIds()) {
                Optional<SportsTournament> existing = tournamentRepo.findByEventId(eventId);
                if (existing.isPresent()) {
                    tournament = existing.get();
                    break;
                }
            }
        }
        if (tournament == null) {
            tournament = new SportsTournament();
        }
        return applyTournamentFields(tournament, req, allowAdminChat);
    }

    @Override
    @Transactional
    public SportsTournament updateTournamentRecord(Long id, SportsTournamentRequest req, Boolean allowAdminChat) {
        log.info("Updating tournament id={} name={}", id, req.getName());
        // Update path: the tournament is identified authoritatively by its id (with a
        // fallback lookup by linked event id for older callers). We NEVER create a new
        // SportsTournament here — doing so was the cause of tournaments duplicating on edit.
        SportsTournament tournament = tournamentRepo.findById(id)
                .or(() -> tournamentRepo.findByEventId(id))
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsTournament", id));
        return applyTournamentFields(tournament, req, allowAdminChat);
    }

    private SportsTournament applyTournamentFields(SportsTournament tournament, SportsTournamentRequest req, Boolean allowAdminChat) {
        boolean isNew = tournament.getId() == null;

        if (isNew) {
            if (req.getName() == null || req.getName().isBlank()) {
                throw new com.manacommunity.api.exception.InvalidInputException("Tournament name is required");
            }
            if (req.getEventDateStart() == null || req.getEventDateEnd() == null) {
                throw new com.manacommunity.api.exception.InvalidInputException("Tournament start and end dates are required");
            }
        }

        // Map tournament fields selectively to support partial updates
        if (req.getName() != null && !req.getName().isBlank()) {
            tournament.setName(req.getName().trim());
        }
        if (req.getEventDateStart() != null) {
            tournament.setEventDateStart(req.getEventDateStart());
        }
        if (req.getEventDateEnd() != null) {
            tournament.setEventDateEnd(req.getEventDateEnd());
        }
        if (req.getRegistrationDateStart() != null) {
            tournament.setRegistrationDateStart(req.getRegistrationDateStart());
        }
        if (req.getRegistrationDateEnd() != null) {
            tournament.setRegistrationDateEnd(req.getRegistrationDateEnd());
        }
        if (req.getMaxParticipants() != null) {
            tournament.setMaxParticipants(req.getMaxParticipants());
        }
        
        if (req.getContactName() != null) {
            tournament.setContactName(req.getContactName());
        }
        if (req.getContactNumber() != null) {
            tournament.setContactNumber(req.getContactNumber());
        }
        if (req.getContactEmail() != null) {
            tournament.setContactEmail(req.getContactEmail());
        }
        if (req.getContacts() != null) {
            if (tournament.getContacts() != null) {
                tournament.getContacts().clear();
            } else {
                tournament.setContacts(new ArrayList<>());
            }
            tournament.getContacts().addAll(resolveContacts(req.getContacts()));
        }
        if (req.getOtherContacts() != null) {
            tournament.setOtherContacts(req.getOtherContacts());
        }
        
        if (req.getBannerImage() != null) {
            tournament.setBannerImage(req.getBannerImage());
        }
        if (req.getDescription() != null) {
            tournament.setDescription(req.getDescription());
        }
        if (allowAdminChat != null) {
            tournament.setAllowAdminChat(allowAdminChat);
        }
        
        if (req.getStartTime() != null) {
            tournament.setStartTime(req.getStartTime());
        }
        if (req.getDueTime() != null) {
            tournament.setDueTime(req.getDueTime());
        }

        if (req.getCommunityId() != null) {
            tournament.setCommunity(communityRepo.findById(req.getCommunityId()).orElse(null));
        }

        // Resolve existing SportsEvents from req.getSportsEventIds() ONLY if explicitly provided
        if (req.getSportsEventIds() != null) {
            List<SportsEvent> sportsEvents = new ArrayList<>();
            if (!req.getSportsEventIds().isEmpty()) {
                sportsEvents = eventRepo.findAllById(req.getSportsEventIds());
            }

            // Unlink events that are no longer associated
            if (tournament.getSportsEvents() != null) {
                for (SportsEvent oldEvent : new ArrayList<>(tournament.getSportsEvents())) {
                    if (!sportsEvents.contains(oldEvent)) {
                        oldEvent.setTournament(null);
                        eventRepo.save(oldEvent);
                    }
                }
            }

            // Link new/current events & sync tournament-level fields
            tournament.setSportsEvents(new ArrayList<>());
            for (SportsEvent ev : sportsEvents) {
                ev.setTournament(tournament);
                if (tournament.getEventDateStart() != null) ev.setEventDateStart(tournament.getEventDateStart());
                if (tournament.getEventDateEnd() != null) ev.setEventDateEnd(tournament.getEventDateEnd());
                if (tournament.getRegistrationDateStart() != null) ev.setRegistrationDateStart(tournament.getRegistrationDateStart());
                if (tournament.getRegistrationDateEnd() != null) ev.setRegistrationDateEnd(tournament.getRegistrationDateEnd());
                if (tournament.getMaxParticipants() != null) ev.setMaxParticipants(tournament.getMaxParticipants());
                if (tournament.getDescription() != null) ev.setDescription(tournament.getDescription());
                if (tournament.getStartTime() != null) ev.setStartTime(tournament.getStartTime());
                if (tournament.getDueTime() != null) ev.setDueTime(tournament.getDueTime());
                if (tournament.getBannerImage() != null) ev.setBannerImage(tournament.getBannerImage());
                if (tournament.getContactName() != null) ev.setContactName(tournament.getContactName());
                if (tournament.getContactNumber() != null) ev.setContactNumber(tournament.getContactNumber());
                if (tournament.getContactEmail() != null) ev.setContactEmail(tournament.getContactEmail());
                if (tournament.getOtherContacts() != null) ev.setOtherContacts(tournament.getOtherContacts());
                if (req.getTournamentLevel() != null) ev.setTournamentLevel(req.getTournamentLevel());
                tournament.getSportsEvents().add(ev);
                eventRepo.save(ev);
            }
        }

        // Only default to DRAFT for brand-new tournaments; editing must not demote
        // an already-open/completed tournament back to DRAFT.
        if (isNew || tournament.getRegistrationStatus() == null) {
            tournament.setRegistrationStatus(SportsEventStatus.DRAFT);
        }

        // Clear and rebuild sponsors directly from request DTO only if provided
        if (req.getSponsors() != null) {
            if (tournament.getSponsors() != null) {
                tournament.getSponsors().clear();
            } else {
                tournament.setSponsors(new ArrayList<>());
            }

            SportsEvent mainEvent = (tournament.getSportsEvents() != null && !tournament.getSportsEvents().isEmpty())
                    ? tournament.getSportsEvents().get(0)
                    : null;
            for (com.manacommunity.api.dto.SponsorDto s : req.getSponsors()) {
                tournament.getSponsors().add(SportsEventSponsor.builder()
                        .tournament(tournament)
                        .event(mainEvent)
                        .category(s.getCategory())
                        .name(s.getName())
                        .url(s.getUrl())
                        .build());
            }
        }

        if (tournament.getCreatedAt() == null) {
            tournament.setCreatedAt(java.time.LocalDateTime.now());
        }
        tournament.setUpdatedAt(java.time.LocalDateTime.now());

        return tournamentRepo.save(tournament);
    }

    @Override
    @Transactional
    public SportsTournament updateStatus(Long id, String status) {
        log.info("Updating tournament status id={} status={}", id, status);
        SportsEventStatus tournamentStatus;
        try {
            tournamentStatus = SportsEventStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw new com.manacommunity.api.exception.ManaCommunityException(
                    "Invalid event status: '" + status + "'. Valid values: DRAFT, REGISTRATION_OPEN, "
                    + "REGISTRATION_CLOSED, LIVE, COMPLETED, CANCELLED.",
                    org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_STATUS");
        }

        SportsTournament tournament = tournamentRepo.findById(id).orElse(null);
        if (tournament == null) {
            SportsEvent event = eventRepo.findById(id)
                    .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException(
                            "SportsTournament or Event", id));
            tournament = event.getTournament();
            if (tournament == null) {
                throw new com.manacommunity.api.exception.ManaCommunityException(
                        "Event " + id + " is not linked to a tournament.",
                        org.springframework.http.HttpStatus.BAD_REQUEST, "NO_TOURNAMENT");
            }
        }

        tournament.setRegistrationStatus(tournamentStatus);
        SportsTournament saved = tournamentRepo.save(tournament);

        if (tournamentStatus == SportsEventStatus.COMPLETED
                || tournamentStatus == SportsEventStatus.CANCELLED) {
            if (saved.getSportsEvents() != null) {
                for (SportsEvent ev : saved.getSportsEvents()) {
                    ev.setActive(false);
                    ev.setStatus(tournamentStatus);
                    ev.setUpdatedAt(java.time.LocalDateTime.now());
                    eventRepo.save(ev);
                }
            }
        } else {
            if (saved.getSportsEvents() != null) {
                for (SportsEvent ev : saved.getSportsEvents()) {
                    ev.setActive(true);
                    ev.setStatus(tournamentStatus);
                    ev.setUpdatedAt(java.time.LocalDateTime.now());
                    eventRepo.save(ev);
                }
            }
        }

        notifyTournamentParticipants(saved, tournamentStatus);

        if (tournamentStatus == SportsEventStatus.REGISTRATION_OPEN) {
            eventPublisher.publishEvent(new SportsTournamentStatusChangedEvent(saved.getId(), tournamentStatus));
        }

        return saved;
    }

    private void notifyTournamentParticipants(SportsTournament tournament, SportsEventStatus newStatus) {
        try {
            if (tournament.getSportsEvents() == null || tournament.getSportsEvents().isEmpty()) return;

            List<Long> userIds = tournament.getSportsEvents().stream()
                    .flatMap(ev -> regRepo.findByEventId(ev.getId()).stream())
                    .filter(r -> r.getUser() != null && r.getUser().getId() != null)
                    .map(r -> r.getUser().getId())
                    .distinct()
                    .toList();
            if (userIds.isEmpty()) return;

            NotificationType type;
            String title;
            String body;
            NotificationPriority priority;

            switch (newStatus) {
                case REGISTRATION_OPEN -> {
                    type = NotificationType.REGISTRATION_OPEN;
                    title = "Registrations Open — " + tournament.getName();
                    body = "Registrations are now open for " + tournament.getName();
                    priority = NotificationPriority.HIGH;
                }
                case CANCELLED -> {
                    type = NotificationType.EVENT_CANCELLED;
                    title = "SportsTournament Cancelled — " + tournament.getName();
                    body = "This tournament has been cancelled";
                    priority = NotificationPriority.HIGH;
                }
                case COMPLETED -> {
                    type = NotificationType.EVENT_STATUS_CHANGED;
                    title = "SportsTournament Completed — " + tournament.getName();
                    body = "The tournament has concluded. Thank you for participating!";
                    priority = NotificationPriority.NORMAL;
                }
                default -> {
                    type = NotificationType.EVENT_STATUS_CHANGED;
                    title = tournament.getName() + " — Status Update";
                    body = "Status changed to " + newStatus.name().replace('_', ' ').toLowerCase();
                    priority = NotificationPriority.NORMAL;
                }
            }

            notificationService.createBulkNotifications(
                    userIds, type, NotificationCategory.SPORTS,
                    title, body, null,
                    ReferenceType.TOURNAMENT, tournament.getId(),
                    priority, null,
                    tournament.getCommunity() != null ? tournament.getCommunity().getId() : null);
        } catch (Exception e) {
            log.warn("Failed to persist tournament-status notifications for tournament {}: {}",
                    tournament.getId(), e.getMessage());
        }
    }
}
