package com.manacommunity.api.childsecurity.service;

import com.manacommunity.api.childsecurity.entity.ChildExitRequest;
import com.manacommunity.api.childsecurity.entity.EscalationLog;
import com.manacommunity.api.childsecurity.entity.EscalationLog.EscalationMethod;
import com.manacommunity.api.childsecurity.entity.EscalationLog.EscalationOutcome;
import com.manacommunity.api.childsecurity.repository.ChildExitRequestRepository;
import com.manacommunity.api.childsecurity.repository.EscalationLogRepository;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.safety.alert.SafetyAlertDispatcher;
import com.manacommunity.api.telephony.exotel.service.ExotelClient;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;
import java.util.Optional;

/**
 * Delivers one recorded guardian escalation: app/push/SMS, or a phone call with SMS fallback.
 * The escalation log is updated with what actually happened. Deliberately not transactional, so
 * one failed channel cannot roll back the messages already queued on another.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GuardianAlertSender {

    private final EscalationLogRepository escalationRepo;
    private final ChildExitRequestRepository exitRepo;
    private final SafetyAlertDispatcher dispatcher;
    private final ExotelClient exotelClient;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAlertRequested(GuardianAlertRequested event) {
        EscalationLog entry = escalationRepo.findById(event.escalationLogId()).orElse(null);
        if (entry == null) {
            return;
        }
        ChildExitRequest request = exitRepo.findById(entry.getExitRequestId()).orElse(null);
        if (request == null) {
            return;
        }

        String title = "Child exit approval needed";
        String message = request.getChildName() + " is at gate " + request.getGateId() + " (flat "
                + request.getFlatNumber() + ")"
                + (request.getCompanionName() != null && !request.getCompanionName().isBlank()
                        ? " with " + request.getCompanionName() : "")
                + " and needs your approval to leave. Approve or deny in the app, or call the gate.";

        if (entry.getMethod() == EscalationMethod.IVR_CALL) {
            deliverCall(entry, title, message);
        } else {
            boolean sent = deliverMessage(entry, title, message);
            if (!sent) {
                entry.setOutcome(EscalationOutcome.CALL_FAILED);
                entry.setRemarks("No channel accepted the alert");
            } else {
                entry.setRemarks("Alert queued/accepted by channel (awaiting device delivery confirmation)");
            }
        }
        escalationRepo.save(entry);
    }

    private void deliverCall(EscalationLog entry, String title, String message) {
        ExotelClient.CallResult call = exotelClient.ivrCall(entry.getGuardianPhone(),
                "child-exit:" + entry.getExitRequestId() + ":" + entry.getGuardianId());
        if (call.placed()) {
            entry.setIvrCallSid(call.callSid());
            entry.setRemarks("Call queued with Exotel (awaiting call status webhook): " + call.status());
            return;
        }
        boolean smsSent = deliverMessage(entry, title, message);
        entry.setOutcome(EscalationOutcome.CALL_FAILED);
        entry.setRemarks("Call not placed (" + call.error() + "). "
                + (smsSent ? "Message sent instead." : "Message also failed."));
        log.warn("Child exit request {}: {}", entry.getExitRequestId(), entry.getRemarks());
    }

    private boolean deliverMessage(EscalationLog entry, String title, String message) {
        Optional<AppUser> user = dispatcher.findUserByPhone(entry.getGuardianPhone());
        if (entry.getMethod() != EscalationMethod.SMS && user.isPresent()
                && dispatcher.alertUser(user.get().getId(), NotificationCategory.EMERGENCY_SOS, title, message,
                        Map.of("exitRequestId", entry.getExitRequestId(), "guardianId", entry.getGuardianId()),
                        "/child/approvals")) {
            return true;
        }
        return dispatcher.alertPhone(entry.getGuardianPhone(), message);
    }
}
