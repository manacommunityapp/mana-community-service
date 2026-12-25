package com.manacommunity.api.emergency.service;

import com.manacommunity.api.healthguard.entity.EmergencyContact;
import com.manacommunity.api.healthguard.repository.EmergencyContactRepository;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.safety.alert.SafetyAlertDispatcher;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Gets an SOS to people: guards and society admins, the resident's own household, and the
 * resident's emergency contacts. The live socket broadcast alone only reaches open screens.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SosAlertNotifier {

    static final List<String> RESPONDER_ROLES = List.of(
            "GUARD", "SECURITY", "SECURITY_GUARD", "SECURITY_STAFF", "SECURITY_HEAD", "ADMIN", "COMMUNITY_ADMIN");
    public static final int MAX_EMERGENCY_CONTACTS = 5;

    private final AppUserRepository userRepository;
    private final FlatMembershipRepository membershipRepository;
    private final EmergencyContactRepository contactRepository;
    private final SafetyAlertDispatcher dispatcher;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSos(SosAlertRequested sos) {
        String title = (sos.escalation() ? "SOS ESCALATED: " : "SOS: ") + sos.emergencyType().replace('_', ' ');
        String body = sos.residentName() + " needs help"
                + (sos.location() == null || sos.location().isBlank() ? "" : " at " + sos.location()) + ".";
        Map<String, Object> data = Map.of("incidentId", sos.incidentId(), "type", "SOS");

        Set<Long> recipients = new LinkedHashSet<>(responders(sos.communityId()));
        if (recipients.isEmpty()) {
            log.error("SOS {}: community {} has no guard or admin account to alert",
                    sos.incidentId(), sos.communityId());
        }
        recipients.addAll(household(sos.residentUserId()));
        recipients.remove(sos.residentUserId());

        int reached = 0;
        for (Long userId : recipients) {
            if (dispatcher.alertUser(userId, NotificationCategory.EMERGENCY_SOS, title, body, data, "/emergency")) {
                reached++;
            }
        }
        reached += alertEmergencyContacts(sos, title, body, data, recipients);

        if (reached == 0) {
            log.error("SOS {} reached nobody", sos.incidentId());
        } else {
            log.warn("SOS {} alert accepted for {} recipients", sos.incidentId(), reached);
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onGuardSos(GuardSosRaised sos) {
        String body = "A guard has raised an SOS"
                + (sos.message() == null || sos.message().isBlank() ? "." : ": " + sos.message());
        for (Long userId : responders(sos.communityId())) {
            if (!userId.equals(sos.guardUserId())) {
                dispatcher.alertUser(userId, NotificationCategory.EMERGENCY_SOS, "GUARD SOS", body,
                        Map.of("guardSosId", sos.sosId(), "type", "GUARD_SOS"), "/emergency");
            }
        }
    }

    private Set<Long> responders(Long communityId) {
        Set<Long> ids = new LinkedHashSet<>();
        if (communityId == null) {
            return ids;
        }
        for (String role : RESPONDER_ROLES) {
            for (AppUser user : userRepository.findActiveStaffToAlert(communityId, role)) {
                ids.add(user.getId());
            }
        }
        return ids;
    }

    private Set<Long> household(Long residentUserId) {
        Set<Long> ids = new LinkedHashSet<>();
        for (FlatMembership own : membershipRepository.findByUserIdWithFlatAndCommunity(residentUserId)) {
            if ("REVOKED".equalsIgnoreCase(own.getAppAccessStatus())) {
                continue;
            }
            for (FlatMembership other : membershipRepository.findByFlatIdWithUser(own.getFlat().getId())) {
                if (!"REVOKED".equalsIgnoreCase(other.getAppAccessStatus())) {
                    ids.add(other.getUser().getId());
                }
            }
        }
        return ids;
    }

    private int alertEmergencyContacts(SosAlertRequested sos, String title, String body,
                                       Map<String, Object> data, Set<Long> alreadyAlerted) {
        List<EmergencyContact> contacts = contactRepository
                .findByUserIdAndNotifyOnSosTrueAndIsActiveTrueOrderByPriorityAsc(sos.residentUserId());
        int reached = 0;
        for (EmergencyContact contact : contacts.stream().limit(MAX_EMERGENCY_CONTACTS).toList()) {
            Optional<AppUser> account = dispatcher.findUserByPhone(contact.getPhone());
            if (account.isPresent() && alreadyAlerted.contains(account.get().getId())) {
                continue;
            }
            // Always text emergency contacts: most are outside the society and have no app.
            boolean texted = dispatcher.alertPhone(contact.getPhone(), title + ". " + body);
            boolean pushed = account.isPresent() && dispatcher.alertUser(account.get().getId(),
                    NotificationCategory.EMERGENCY_SOS, title, body, data, "/emergency");
            if (texted || pushed) {
                reached++;
            }
        }
        return reached;
    }
}
