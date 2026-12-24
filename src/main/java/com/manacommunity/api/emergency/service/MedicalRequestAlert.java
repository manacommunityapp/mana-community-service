package com.manacommunity.api.emergency.service;

import com.manacommunity.api.emergency.dto.SosIncidentResponse;
import com.manacommunity.api.emergency.dto.SosResolveRequest;
import com.manacommunity.api.emergency.dto.SosTriggerRequest;
import com.manacommunity.api.emergency.entity.SosIncident;
import com.manacommunity.api.emergency.entity.SosIncident.EmergencyType;
import com.manacommunity.api.emergency.entity.SosIncident.IncidentStatus;
import com.manacommunity.api.emergency.entity.SosIncident.Severity;
import com.manacommunity.api.emergency.repository.SosIncidentRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Raises an ambulance or callback request as a medical SOS, so the society's guards and admins are
 * alerted and see it in the live list they already work from. Saving the request alone reaches nobody.
 */
@Component
@RequiredArgsConstructor
public class MedicalRequestAlert {

    private final SosIncidentService sosService;
    private final SosIncidentRepository incidents;
    private final AppUserRepository users;

    /** Fails, and so undoes the request, when there is no society to alert: the resident must know to phone. */
    @Transactional
    public void raise(Long residentUserId, String reference, String address, String message) {
        AppUser resident = users.findById(residentUserId).orElse(null);
        if (resident == null || resident.getCommunity() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Nobody was alerted because your account is not linked to a society. Call 108 for an ambulance now.");
        }
        boolean hasAddress = address != null && !address.isBlank();
        SosIncidentResponse raised = sosService.triggerSos(resident, new SosTriggerRequest(
                EmergencyType.MEDICAL, Severity.CRITICAL,
                hasAddress ? null : resident.getFlatNo(), hasAddress ? null : resident.getBlock(),
                null, null, hasAddress ? cut(address.trim(), 200) : null, cut(message, 500), false));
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
