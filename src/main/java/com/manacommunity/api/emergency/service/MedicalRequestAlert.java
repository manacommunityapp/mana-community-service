package com.manacommunity.api.emergency.service;

import com.manacommunity.api.emergency.dto.SosIncidentResponse;
import com.manacommunity.api.emergency.dto.SosResolveRequest;
import com.manacommunity.api.emergency.dto.SosTriggerRequest;
import com.manacommunity.api.emergency.entity.SosIncident;
import com.manacommunity.api.emergency.entity.SosIncident.EmergencyType;
import com.manacommunity.api.emergency.entity.SosIncident.IncidentStatus;
import com.manacommunity.api.emergency.entity.SosIncident.Severity;
import com.manacommunity.api.emergency.repository.SosIncidentRepository;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Raises an ambulance request, callback request or HealthGuard SOS as a medical SOS, so the society's guards and admins are
 * alerted and see it in the live list they already work from. Saving the request alone reaches nobody.
 */
@Component
@RequiredArgsConstructor
public class MedicalRequestAlert {

    private static final List<String> OFFICE_ROLES = List.of("ADMIN", "COMMUNITY_ADMIN");

    private final SosIncidentService sosService;
    private final SosIncidentRepository incidents;
    private final AppUserRepository users;
    private final ApplicationEventPublisher events;

    /** Fails, and so undoes the request, when there is no society to alert: the resident must know to phone. */
    @Transactional
    public void raise(Long residentUserId, String reference, String address, String message) {
        AppUser resident = users.findById(residentUserId).orElse(null);
        if (resident == null || resident.getCommunity() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Nobody was alerted because your account is not linked to a society. Call 108 for an ambulance now.");
        }
        send(resident, reference, Severity.CRITICAL, address, null, null, message);
    }

    /**
     * Tells the society's admins, not the guards, about a health request that is not an emergency.
     * Fails, and so undoes the request, when there is no admin to tell.
     */
    @Transactional
    public void tellOffice(Long residentUserId, String title, String details) {
        AppUser resident = users.findById(residentUserId).orElse(null);
        Long communityId = resident == null || resident.getCommunity() == null ? null : resident.getCommunity().getId();
        Set<Long> admins = communityId == null ? Set.of() : OFFICE_ROLES.stream()
                .flatMap(role -> users.findActiveStaffToAlert(communityId, role).stream())
                .map(AppUser::getId).collect(Collectors.toCollection(LinkedHashSet::new));
        if (admins.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Your request was not sent because your society has no admin in the app to receive it.");
        }
        String from = Stream.of(resident.getFullName(), resident.getBlock(), resident.getFlatNo(), resident.getPhone())
                .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(", "));
        admins.forEach(id -> events.publishEvent(new ResidentNoticeRequested(
                id, communityId, title, "From " + from + ". " + details, "/notifications")));
    }

    /**
     * An SOS never fails for want of a society: the resident's emergency contacts are still alerted.
     */
    @Transactional
    public void raiseSos(AppUser resident, Long sourceId, String reference, Severity severity, String address,
                         Double latitude, Double longitude, String message) {
        if (resident.getCommunity() == null) {
            alertContactsOnly(resident, sourceId, address, false);
        } else {
            send(resident, reference, severity, address, latitude, longitude, message);
        }
    }

    /** Alerts everyone again because nobody has responded. */
    @Transactional
    public void escalate(AppUser resident, Long sourceId, String reference, String address) {
        SosIncident open = incidents.findByIdempotencyKey(reference).filter(MedicalRequestAlert::isOpen).orElse(null);
        // An account can move to another society while its SOS is open; escalating as that account would fail.
        if (open != null && resident.getCommunity() != null
                && resident.getCommunity().getId().equals(open.getCommunity().getId())) {
            sosService.escalateSos(resident, open.getId());
        } else {
            alertContactsOnly(resident, sourceId, address, true);
        }
    }

    @Transactional
    public void acknowledge(Long staffUserId, String reference) {
        incidents.findByIdempotencyKey(reference).filter(MedicalRequestAlert::isOpen).ifPresent(incident ->
                users.findById(staffUserId).ifPresent(staff -> sosService.acknowledgeSos(staff, incident.getId())));
    }

    /** How many guards and admins an SOS from this resident goes to. */
    @Transactional(readOnly = true)
    public int staffToAlert(AppUser resident) {
        if (resident.getCommunity() == null) {
            return 0;
        }
        return (int) SosAlertNotifier.RESPONDER_ROLES.stream()
                .flatMap(role -> users.findActiveStaffToAlert(resident.getCommunity().getId(), role).stream())
                .map(AppUser::getId).filter(id -> !id.equals(resident.getId())).distinct().count();
    }

    private void alertContactsOnly(AppUser resident, Long sourceId, String address, boolean escalation) {
        events.publishEvent(new SosAlertRequested(sourceId, null, resident.getId(), resident.getFullName(), address,
                EmergencyType.MEDICAL.name(), escalation));
    }

    private void send(AppUser resident, String reference, Severity severity, String address,
                      Double latitude, Double longitude, String message) {
        boolean hasAddress = address != null && !address.isBlank();
        SosIncidentResponse raised = sosService.triggerSos(resident, new SosTriggerRequest(
                EmergencyType.MEDICAL, severity,
                hasAddress ? null : resident.getFlatNo(), hasAddress ? null : resident.getBlock(),
                latitude, longitude, hasAddress ? cut(address.trim(), 200) : null, cut(message, 500), false));
        incidents.findById(raised.id()).ifPresent(incident -> {
            incident.setIdempotencyKey(reference);
            incidents.save(incident);
        });
    }

    /** Closes the alert when the request behind it ends, so guards don't answer a cancelled one. */
    @Transactional
    public void close(Long actorUserId, String reference, String note) {
        incidents.findByIdempotencyKey(reference).filter(MedicalRequestAlert::isOpen).ifPresent(incident ->
                users.findById(actorUserId).ifPresent(actor -> sosService.resolveSos(actor, incident.getId(),
                        new SosResolveRequest(IncidentStatus.RESOLVED, note, false))));
    }

    private static boolean isOpen(SosIncident incident) {
        return incident.getStatus() != IncidentStatus.RESOLVED && incident.getStatus() != IncidentStatus.FALSE_ALARM;
    }

    /** Shortens text to its column. An emergency request must never fail because someone typed too much. */
    public static String cut(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
