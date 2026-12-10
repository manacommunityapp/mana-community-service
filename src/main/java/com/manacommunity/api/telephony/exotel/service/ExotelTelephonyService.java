package com.manacommunity.api.telephony.exotel.service;

import com.manacommunity.api.childsecurity.entity.EscalationLog;
import com.manacommunity.api.childsecurity.repository.EscalationLogRepository;
import com.manacommunity.api.resilience.GatewayFailoverRouter;
import com.manacommunity.api.telephony.exotel.entity.ExotelCallSession;
import com.manacommunity.api.telephony.exotel.repository.ExotelCallSessionRepository;
import com.manacommunity.api.visitor.entity.VisitorAuditLog;
import com.manacommunity.api.visitor.repository.VisitorAuditLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Exotel IVR / Click-to-Call & Masked Number Bridge Adapter integrated with
 * {@link GatewayFailoverRouter} for circuit-broken failover and Push+SMS fallback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExotelTelephonyService {

    private final ExotelCallSessionRepository callRepo;

    @Autowired(required = false)
    private GatewayFailoverRouter failoverRouter;

    @Autowired(required = false)
    private org.springframework.core.env.Environment environment;

    @Autowired(required = false)
    private ExotelClient exotelClient;

    @Autowired(required = false)
    private EscalationLogRepository escalationLogRepository;

    @Autowired(required = false)
    private VisitorAuditLogRepository visitorAuditLogRepository;

    public void setEscalationLogRepository(EscalationLogRepository escalationLogRepository) {
        this.escalationLogRepository = escalationLogRepository;
    }

    public void setVisitorAuditLogRepository(VisitorAuditLogRepository visitorAuditLogRepository) {
        this.visitorAuditLogRepository = visitorAuditLogRepository;
    }

    @Value("${app.exotel.enabled:false}")
    private boolean exotelEnabled;

    @Value("${app.exotel.caller-id:+918040000000}")
    private String defaultVirtualNumber;

    @Value("${app.exotel.webhook-token:}")
    private String webhookToken;

    public void setExotelClient(ExotelClient exotelClient) {
        this.exotelClient = exotelClient;
    }

    public void setFailoverRouter(GatewayFailoverRouter failoverRouter) {
        this.failoverRouter = failoverRouter;
    }

    public boolean isExotelEnabled() {
        return exotelEnabled;
    }

    public boolean verifyWebhookToken(String providedToken) {
        if (webhookToken == null || webhookToken.isBlank()) {
            // Allow unset token only in direct non-Spring unit tests or local/test profiles
            return isDevOrTestEnvironment();
        }
        if (providedToken == null || providedToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                webhookToken.trim().getBytes(StandardCharsets.UTF_8),
                providedToken.trim().getBytes(StandardCharsets.UTF_8));
    }

    private boolean isDevOrTestEnvironment() {
        if (environment == null) {
            return true;
        }
        return java.util.Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "local".equalsIgnoreCase(p) || "test".equalsIgnoreCase(p));
    }

    @Transactional
    public ExotelCallSession initiateMaskedBridgeCall(
            Long communityId,
            Long flatId,
            String fromNumber,
            String toNumber,
            String virtualNumber) {
        String callerId = (virtualNumber != null && !virtualNumber.isBlank()) ? virtualNumber : defaultVirtualNumber;
        // Local reference used until (and unless) Exotel assigns a real call SID.
        String localSid = "exo-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String callSid = localSid;
        String routingMode = "IVR_PRIMARY";
        String initialStatus = "SANDBOX_SIMULATED";

        if (failoverRouter != null) {
            GatewayFailoverRouter.GatewayResult<String> result = failoverRouter.executeIvrWithFailover(
                    () -> localSid,
                    () -> "sip-backup-" + localSid);
            routingMode = result.getProviderUsed();
            if (result.isDegradedMode()) {
                initialStatus = "DEGRADED_PUSH_SMS_FALLBACK";
            }
        }

        // With Exotel enabled the status comes from Exotel itself: no SID, no "ringing".
        if (exotelEnabled) {
            ExotelClient.CallResult call = exotelClient != null
                    ? exotelClient.bridge(fromNumber, toNumber, callerId, "flat:" + flatId)
                    : null;
            if (call != null && call.placed()) {
                callSid = call.callSid();
                initialStatus = call.status();
            } else {
                initialStatus = call != null ? call.status() : ExotelClient.NOT_CONFIGURED;
                log.warn("Masked bridge call for flat {} was not placed: {}", flatId,
                        call != null ? call.error() : "no Exotel client available");
            }
        }

        ExotelCallSession session = ExotelCallSession.builder()
                .callSid(callSid)
                .communityId(communityId)
                .flatId(flatId)
                .fromNumber(fromNumber)
                .toNumber(toNumber)
                .virtualNumber(callerId)
                .direction("OUTBOUND_BRIDGE")
                .status(initialStatus)
                .provider("EXOTEL")
                .routingMode(routingMode)
                .build();
        return callRepo.save(session);
    }

    @Transactional
    public ExotelCallSession handleStatusCallback(Map<String, String> params, String rawPayload) {
        String callSid = params.getOrDefault("CallSid", params.getOrDefault("callSid", ""));
        if (callSid.isBlank()) {
            throw new IllegalArgumentException("CallSid is required in Exotel status callback");
        }
        String status = params.getOrDefault("Status", params.getOrDefault("status", "COMPLETED")).toUpperCase();
        int duration = 0;
        try {
            String durStr = params.getOrDefault("DialCallDuration", params.getOrDefault("ConversationDuration", "0"));
            duration = Integer.parseInt(durStr.trim());
        } catch (NumberFormatException ignored) {
            duration = 0;
        }
        String recordingUrl = params.getOrDefault("RecordingUrl", params.get("recordingUrl"));

        ExotelCallSession session = callRepo.findByCallSid(callSid)
                .orElseGet(() -> ExotelCallSession.builder()
                        .callSid(callSid)
                        .fromNumber(params.getOrDefault("From", "UNKNOWN"))
                        .toNumber(params.getOrDefault("To", "UNKNOWN"))
                        .virtualNumber(params.getOrDefault("CallFrom", defaultVirtualNumber))
                        .direction("INBOUND")
                        .provider("EXOTEL")
                        .routingMode("IVR_PRIMARY")
                        .build());

        session.setStatus(status);
        session.setDurationSeconds(duration);
        if (recordingUrl != null && !recordingUrl.isBlank()) {
            session.setRecordingUrl(recordingUrl);
        }
        if (rawPayload != null) {
            session.setRawPayload(rawPayload);
        }
        ExotelCallSession saved = callRepo.save(session);
        reconcileDownstreamCallLogs(callSid, status, duration, params);
        return saved;
    }

    private void reconcileDownstreamCallLogs(String callSid, String status, int duration, Map<String, String> params) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (escalationLogRepository != null) {
            escalationLogRepository.findFirstByIvrCallSidOrderByIdDesc(callSid).ifPresent(esc -> {
                switch (normalized) {
                    case "COMPLETED", "ANSWERED" ->
                            esc.setRemarks("Call answered/completed via Exotel (" + duration + "s)");
                    case "NO-ANSWER", "NO_ANSWER" -> {
                        if (esc.getOutcome() == EscalationLog.EscalationOutcome.PENDING) {
                            esc.setOutcome(EscalationLog.EscalationOutcome.NO_RESPONSE);
                        }
                        esc.setRemarks("Exotel call unanswered (" + normalized + ")");
                    }
                    case "BUSY", "FAILED", "CANCELED", "CANCELLED" -> {
                        if (esc.getOutcome() == EscalationLog.EscalationOutcome.PENDING) {
                            esc.setOutcome(EscalationLog.EscalationOutcome.CALL_FAILED);
                        }
                        esc.setRemarks("Exotel call failed/busy (" + normalized + ")");
                    }
                    default -> esc.setRemarks("Exotel call status: " + normalized);
                }
                escalationLogRepository.save(esc);
            });
        }

        if (visitorAuditLogRepository != null) {
            String customField = params.getOrDefault("CustomField", params.getOrDefault("customField", ""));
            if (customField != null && customField.startsWith("visitor:")) {
                try {
                    long passId = Long.parseLong(customField.substring("visitor:".length()).split(":", 2)[0]);
                    visitorAuditLogRepository.save(VisitorAuditLog.builder()
                            .visitorPassId(passId)
                            .action("RESIDENT_CALL_" + normalized.replace('-', '_'))
                            .performedBy("EXOTEL_WEBHOOK")
                            .details("Exotel callback status=" + normalized + " (sid=" + callSid + ", duration=" + duration + "s)")
                            .timestamp(java.time.LocalDateTime.now())
                            .build());
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    @Transactional(readOnly = true)
    public List<ExotelCallSession> listCommunityCalls(Long communityId) {
        return callRepo.findTop50ByCommunityIdOrderByCreatedAtDesc(communityId);
    }
}
