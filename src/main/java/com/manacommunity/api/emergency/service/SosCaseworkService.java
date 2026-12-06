package com.manacommunity.api.emergency.service;

import com.manacommunity.api.emergency.dto.SosIncidentResponse;
import com.manacommunity.api.emergency.entity.SosIncident;
import com.manacommunity.api.emergency.entity.SosIncidentNote;
import com.manacommunity.api.emergency.repository.SosIncidentNoteRepository;
import com.manacommunity.api.emergency.repository.SosIncidentRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** Working an open incident: arrival estimates and notes, within the caller's own society. */
@Service
@RequiredArgsConstructor
public class SosCaseworkService {

    private static final int MAX_ETA_MINUTES = 240;

    private final SosIncidentRepository incidents;
    private final SosIncidentNoteRepository notes;
    private final ApplicationEventPublisher events;

    public record NoteView(Long id, String author, String note, LocalDateTime createdAt) {
    }

    /** Records when help should arrive and tells the person waiting for it. */
    @Transactional
    public SosIncidentResponse setArrivalEstimate(AppUser responder, Long incidentId, int minutes) {
        if (!isResponder(responder)) {
            throw new UnauthorizedActionException("Only responders can set an arrival estimate");
        }
        if (minutes < 0 || minutes > MAX_ETA_MINUTES) {
            throw new InvalidInputException("The arrival estimate must be between 0 and " + MAX_ETA_MINUTES + " minutes.");
        }
        SosIncident incident = inOwnSociety(responder, incidentId);
        incident.setEtaMinutes(minutes);
        incidents.save(incident);
        save(incidentId, responder, "Arrival expected in " + minutes + " minutes");
        events.publishEvent(new ResidentNoticeRequested(
                incident.getResident().getId(), incident.getCommunity().getId(),
                "Help is on the way",
                responder.getFullName() + " expects to reach you in " + minutes + " minutes.",
                "/emergency"));
        return SosIncidentResponse.from(incident);
    }

    @Transactional(readOnly = true)
    public List<NoteView> notes(AppUser user, Long incidentId) {
        visibleTo(user, incidentId);
        return notes.findByIncidentIdOrderByCreatedAtAsc(incidentId).stream().map(SosCaseworkService::view).toList();
    }

    @Transactional
    public NoteView addNote(AppUser user, Long incidentId, String text) {
        visibleTo(user, incidentId);
        if (text == null || text.isBlank()) {
            throw new InvalidInputException("The note is empty.");
        }
        return view(save(incidentId, user, text.trim()));
    }

    /** The same people the incident endpoints let act on an SOS. */
    private static boolean isResponder(AppUser user) {
        return CommunityStaff.is(user) || user.hasRole("STAFF") || user.hasRole("FACILITY_ADMIN");
    }

    private SosIncidentNote save(Long incidentId, AppUser author, String text) {
        return notes.save(SosIncidentNote.builder()
                .incidentId(incidentId)
                .authorName(author.getFullName())
                .note(text.length() > 1000 ? text.substring(0, 1000) : text)
                .createdAt(LocalDateTime.now())
                .build());
    }

    /** Staff see every incident of their society; a resident sees only their own. */
    private SosIncident visibleTo(AppUser user, Long incidentId) {
        SosIncident incident = inOwnSociety(user, incidentId);
        if (!isResponder(user) && !incident.getResident().getId().equals(user.getId())) {
            throw new ResourceNotFoundException("SosIncident", incidentId);
        }
        return incident;
    }

    private SosIncident inOwnSociety(AppUser user, Long incidentId) {
        Long communityId = CommunityStaff.communityOf(user);
        return incidents.findById(incidentId)
                .filter(i -> i.getCommunity() != null && communityId.equals(i.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("SosIncident", incidentId));
    }

    private static NoteView view(SosIncidentNote n) {
        return new NoteView(n.getId(), n.getAuthorName(), n.getNote(), n.getCreatedAt());
    }
}
