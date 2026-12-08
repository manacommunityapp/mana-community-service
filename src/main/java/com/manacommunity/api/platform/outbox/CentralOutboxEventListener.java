package com.manacommunity.api.platform.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.model.NotificationCategory;
import com.manacommunity.api.model.NotificationPriority;
import com.manacommunity.api.model.NotificationType;
import com.manacommunity.api.model.ReferenceType;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.service.NotificationManagementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Central event listener consuming domain events relayed from {@link OutboxRelayScheduler}.
 * Decouples background processing and notification delivery from primary database transactions.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CentralOutboxEventListener {

    private final NotificationManagementService notificationService;
    private final com.manacommunity.api.repository.NotificationRepository notificationRepo;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private ExpoPushService expoPushService;

    @Autowired(required = false)
    private CanonicalLedgerPostingService canonicalLedgerPostingService;

    @EventListener
    public void onOutboxEventRelayed(OutboxEventRelayed event) {
        log.info("[OutboxRelayed] Received eventType={} aggregateType={} aggregateId={} communityId={}",
                event.getEventType(), event.getAggregateType(), event.getAggregateId(), event.getCommunityId());
        try {
            switch (event.getEventType()) {
                case "VisitorArrived" -> handleVisitorArrived(event);
                case "VisitorCheckedIn" -> handleVisitorCheckedIn(event);
                case "VisitorCheckedOut" -> handleVisitorCheckedOut(event);
                case "VisitorOverstay" -> handleVisitorOverstay(event);
                case "GatewayPaymentCaptured" -> handlePaymentCaptured(event);
                case "LedgerPostingRetryRequested" -> handleLedgerPostingRetry(event);
                default -> log.debug("[OutboxRelayed] Default handling for eventType={}", event.getEventType());
            }
        } catch (Exception ex) {
            log.error("[OutboxRelayed] Failed to process relayed outbox event {}: {}",
                    event.getEventType(), ex.getMessage(), ex);
        }
    }

    private void handleLedgerPostingRetry(OutboxEventRelayed event) {
        if (canonicalLedgerPostingService == null || event.getPayload() == null) {
            return;
        }
        FinancialPostingCommand cmd = objectMapper.convertValue(event.getPayload(), FinancialPostingCommand.class);
        canonicalLedgerPostingService.postOrSkipIfUninitialized(cmd);
    }

    private void handleVisitorArrived(OutboxEventRelayed event) {
        Map<String, Object> data = extractPayload(event.getPayload());
        Long passId = getLongValue(data, "passId");
        String visitorName = getStringValue(data, "visitorName", "Visitor");
        String flatNumber = getStringValue(data, "flatNumber", "");
        String purpose = getStringValue(data, "purpose", "Visit");
        boolean pushAlreadyDispatched = Boolean.TRUE.equals(data.get("pushDispatched"));

        List<Long> residentIds = extractLongList(data.get("residentIds"));
        Long singleResidentId = getLongValue(data, "residentId");
        if (singleResidentId != null && singleResidentId > 0 && !residentIds.contains(singleResidentId)) {
            residentIds.add(singleResidentId);
        }
        if (residentIds.isEmpty()) {
            log.debug("[OutboxRelayed] VisitorArrived passId={} has no residentIds to notify", passId);
            return;
        }

        String title = "Visitor Approval Request";
        String body = visitorName + " is waiting at the gate"
                + (!flatNumber.isBlank() ? " for flat " + flatNumber : "")
                + ". Purpose: " + purpose;

        for (Long residentId : residentIds) {
            if (passId != null && notificationRepo.existsByUserIdAndReferenceTypeAndReferenceIdAndType(
                    residentId, ReferenceType.VISITOR_PASS, passId, NotificationType.VISITOR_PENDING)) {
                continue;
            }
            notificationService.createNotification(
                    residentId,
                    NotificationType.VISITOR_PENDING,
                    NotificationCategory.SECURITY,
                    title,
                    body,
                    "/visitors",
                    ReferenceType.VISITOR_PASS,
                    passId,
                    NotificationPriority.HIGH,
                    null,
                    event.getCommunityId()
            );
        }

        if (!pushAlreadyDispatched && expoPushService != null) {
            Map<String, Object> pushPayload = new HashMap<>();
            pushPayload.put("type", "VISITOR_PENDING");
            if (passId != null) pushPayload.put("passId", passId);
            pushPayload.put("visitorName", visitorName);
            pushPayload.put("flatNumber", flatNumber);
            pushPayload.put("purpose", purpose);
            expoPushService.sendToUsers(residentIds, title, body, pushPayload, "default");
            log.info("[OutboxRelayed] Dispatched fallback Expo Push for VisitorArrived passId={} to {} residents",
                    passId, residentIds.size());
        }
    }

    private List<Long> extractLongList(Object raw) {
        List<Long> result = new ArrayList<>();
        if (raw instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (item instanceof Number n && n.longValue() > 0) {
                    result.add(n.longValue());
                } else if (item != null) {
                    try {
                        long parsed = Long.parseLong(item.toString());
                        if (parsed > 0) result.add(parsed);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return result;
    }

    private void handleVisitorCheckedIn(OutboxEventRelayed event) {
        Map<String, Object> data = extractPayload(event.getPayload());
        Long residentId = getLongValue(data, "residentId");
        if (residentId != null && residentId > 0) {
            Long passId = getLongValue(data, "passId");
            if (passId != null && notificationRepo.existsByUserIdAndReferenceTypeAndReferenceIdAndType(
                    residentId, ReferenceType.VISITOR_PASS, passId, NotificationType.VISITOR_CHECK_IN)) {
                log.debug("[OutboxRelayed] Check-in notification already exists for passId={} residentId={}", passId, residentId);
                return;
            }

            String visitorName = getStringValue(data, "visitorName", "Visitor");
            String flatNumber = getStringValue(data, "flatNumber", "");

            notificationService.createNotification(
                    residentId,
                    NotificationType.VISITOR_CHECK_IN,
                    NotificationCategory.SECURITY,
                    "Visitor Arrived",
                    visitorName + " has entered the gate" + (!flatNumber.isBlank() ? " for flat " + flatNumber : "") + ".",
                    "/visitors",
                    ReferenceType.VISITOR_PASS,
                    passId,
                    NotificationPriority.HIGH,
                    null,
                    event.getCommunityId()
            );
            log.info("[OutboxRelayed] Entry notification dispatched to resident {} for visitor {}", residentId, visitorName);
        }
    }

    private void handleVisitorCheckedOut(OutboxEventRelayed event) {
        Map<String, Object> data = extractPayload(event.getPayload());
        Long residentId = getLongValue(data, "residentId");
        if (residentId != null && residentId > 0) {
            Long passId = getLongValue(data, "passId");
            if (passId != null && notificationRepo.existsByUserIdAndReferenceTypeAndReferenceIdAndType(
                    residentId, ReferenceType.VISITOR_PASS, passId, NotificationType.VISITOR_CHECK_OUT)) {
                log.debug("[OutboxRelayed] Check-out notification already exists for passId={} residentId={}", passId, residentId);
                return;
            }

            String visitorName = getStringValue(data, "visitorName", "Visitor");

            notificationService.createNotification(
                    residentId,
                    NotificationType.VISITOR_CHECK_OUT,
                    NotificationCategory.SECURITY,
                    "Visitor Departed",
                    visitorName + " has checked out at the security gate.",
                    "/visitors",
                    ReferenceType.VISITOR_PASS,
                    passId,
                    NotificationPriority.LOW,
                    null,
                    event.getCommunityId()
            );
            log.info("[OutboxRelayed] Exit notification dispatched to resident {} for visitor {}", residentId, visitorName);
        }
    }

    private void handleVisitorOverstay(OutboxEventRelayed event) {
        Map<String, Object> data = extractPayload(event.getPayload());
        Long residentId = getLongValue(data, "residentId");
        if (residentId != null && residentId > 0) {
            Long passId = getLongValue(data, "passId");
            if (passId != null && notificationRepo.existsByUserIdAndReferenceTypeAndReferenceIdAndType(
                    residentId, ReferenceType.VISITOR_PASS, passId, NotificationType.VISITOR_OVERSTAY_ALERT)) {
                log.debug("[OutboxRelayed] Overstay alert notification already exists for passId={} residentId={}", passId, residentId);
                return;
            }

            String visitorName = getStringValue(data, "visitorName", "Visitor");
            String reason = getStringValue(data, "reason", "");

            notificationService.createNotification(
                    residentId,
                    NotificationType.VISITOR_OVERSTAY_ALERT,
                    NotificationCategory.SECURITY,
                    "Visitor Overstay Alert",
                    "Visitor " + visitorName + " has exceeded their scheduled duration." + (!reason.isBlank() ? " Note: " + reason : ""),
                    "/visitors",
                    ReferenceType.VISITOR_PASS,
                    passId,
                    NotificationPriority.HIGH,
                    null,
                    event.getCommunityId()
            );
            log.info("[OutboxRelayed] Overstay alert notification dispatched to resident {}", residentId);
        }
    }

    private void handlePaymentCaptured(OutboxEventRelayed event) {
        log.info("[OutboxRelayed] Payment captured event recorded in audit pipeline for aggregateId={}",
                event.getAggregateId());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractPayload(Object payload) {
        if (payload instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        if (payload instanceof String jsonStr && !jsonStr.isBlank()) {
            try {
                return objectMapper.readValue(jsonStr, Map.class);
            } catch (Exception ignored) {}
        }
        return Map.of();
    }

    private String getStringValue(Map<String, Object> data, String key, String defaultValue) {
        Object val = data.get(key);
        return val != null ? String.valueOf(val) : defaultValue;
    }

    private Long getLongValue(Map<String, Object> data, String key) {
        Object val = data.get(key);
        if (val instanceof Number num) {
            return num.longValue();
        }
        if (val instanceof String str && !str.isBlank()) {
            try {
                return Long.parseLong(str);
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }
}
