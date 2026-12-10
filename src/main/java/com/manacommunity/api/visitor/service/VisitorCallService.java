package com.manacommunity.api.visitor.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.telephony.exotel.service.ExotelClient;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.visitor.entity.VisitorAuditLog;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorAuditLogRepository;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Rings the resident when a visitor at the gate gets no answer in the app: automatically once, and
 * again when the guard asks. Numbers stay on the server. Not transactional, so no database
 * transaction is held open while the telephony provider is called.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VisitorCallService {

    static final String CALLED = "RESIDENT_CALLED";
    static final String CALL_FAILED = "RESIDENT_CALL_FAILED";
    private static final int MAX_CALLS = 3;
    private static final int GIVE_UP_AFTER_MINUTES = 10;

    private final VisitorPassRepository passes;
    private final VisitorAuditLogRepository audit;
    private final ExotelClient exotel;

    @Value("${app.visitor.call-after-seconds:45}")
    private int callAfterSeconds;

    public record CallOutcome(boolean placed, String message) {
    }

    @Scheduled(fixedDelayString = "${app.visitor.call-sweep-ms:15000}",
            initialDelayString = "${app.visitor.call-sweep-ms:15000}")
    public void callUnanswered() {
        if (exotel.canRunIvr()) {
            sweep(LocalDateTime.now());
        }
    }

    void sweep(LocalDateTime now) {
        for (VisitorPass pass : passes.findByStatusAndGuardInIsNotNullAndCreatedAtBetween(VisitorPass.PassStatus.PENDING,
                now.minusMinutes(GIVE_UP_AFTER_MINUTES), now.minusSeconds(callAfterSeconds))) {
            try {
                if (callsMade(pass.getId()) == 0 && hasPhone(pass.getResident())) {
                    record(pass, "System", exotel.ivrCall(pass.getResident().getPhone(), reference(pass)));
                }
            } catch (Exception e) {
                log.error("Could not call the resident for visitor pass {}: {}", pass.getId(), e.getMessage());
            }
        }
    }

    /** A guard asks for the resident: connects the two phones where possible, otherwise rings the resident. */
    public CallOutcome callResident(Long passId, AppUser guard) {
        VisitorPass pass = passes.findWithPeopleById(passId)
                .filter(p -> guard.getCommunity() != null && p.getCommunity() != null
                        && guard.getCommunity().getId().equals(p.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Visitor pass", passId));
        if (pass.getStatus() != VisitorPass.PassStatus.PENDING) {
            throw new InvalidInputException("This visitor request is already " + pass.getStatus() + ".");
        }
        if (!hasPhone(pass.getResident())) {
            return new CallOutcome(false, "The resident has no phone number on file. Use the intercom.");
        }
        boolean connect = exotel.canBridge() && hasPhone(guard);
        if (!connect && !exotel.canRunIvr()) {
            return new CallOutcome(false, "Calling is not set up for this society. Use the intercom.");
        }
        if (callsMade(passId) >= MAX_CALLS) {
            return new CallOutcome(false, "The resident has already been called " + MAX_CALLS + " times.");
        }
        ExotelClient.CallResult result = connect
                ? exotel.bridge(guard.getPhone(), pass.getResident().getPhone(), null, reference(pass))
                : exotel.ivrCall(pass.getResident().getPhone(), reference(pass));
        record(pass, guard.getFullName(), result);
        if (!result.placed()) {
            return new CallOutcome(false, "The call could not be placed. Use the intercom.");
        }
        return new CallOutcome(true, connect
                ? "Your phone will ring, then you are connected to the resident."
                : "The resident is being called.");
    }

    private long callsMade(Long passId) {
        return audit.findByVisitorPassIdOrderByTimestampDesc(passId).stream()
                .filter(entry -> CALLED.equals(entry.getAction()) || CALL_FAILED.equals(entry.getAction()))
                .count();
    }

    private void record(VisitorPass pass, String by, ExotelClient.CallResult result) {
        String detail = result.placed()
                ? "Call queued with Exotel (sid=" + result.callSid() + ", status=" + result.status() + ", awaiting status webhook)"
                : "Call to the resident was not placed (" + result.status() + (result.error() != null ? ": " + result.error() : "") + ")";
        audit.save(VisitorAuditLog.builder()
                .visitorPassId(pass.getId())
                .visitorName(pass.getVisitorName())
                .action(result.placed() ? CALLED : CALL_FAILED)
                .performedBy(by)
                .details(detail.length() > 500 ? detail.substring(0, 500) : detail)
                .timestamp(LocalDateTime.now())
                .build());
    }

    private static boolean hasPhone(AppUser user) {
        return user != null && user.getPhone() != null && !user.getPhone().isBlank();
    }

    private static String reference(VisitorPass pass) {
        return "visitor:" + pass.getId();
    }
}
