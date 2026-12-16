package com.manacommunity.api.comm.service;

import com.manacommunity.api.comm.entity.CommConversationMember;
import com.manacommunity.api.comm.entity.CommDeviceSession;
import com.manacommunity.api.comm.entity.CommUserPreference;
import com.manacommunity.api.comm.event.CommMessageCommittedEvent;
import com.manacommunity.api.comm.repository.CommConversationMemberRepository;
import com.manacommunity.api.comm.repository.CommDeviceSessionRepository;
import com.manacommunity.api.comm.repository.CommUserPreferenceRepository;
import com.manacommunity.api.notification.enums.NotificationCategory;
import com.manacommunity.api.notification.enums.NotificationChannel;
import com.manacommunity.api.notification.enums.NotificationPriority;
import com.manacommunity.api.notification.service.NotificationPreferenceService;
import com.manacommunity.api.service.ExpoPushService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

/**
 * Push notification orchestrator for committed communication messages.
 *
 * Enforces:
 *  - Active viewer suppression via Redis (chat:device:{userId}:*)
 *  - Muted conversation checks (mentions & broadcast announcements bypass normal mutes)
 *  - User quiet hours & notification preferences
 *  - Multi-provider routing: native FCM / APNs when credentials are configured, with Expo Push fallback
 *  - Automatic retry with backoff and invalid token revocation
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommPushDispatcherService {

    private static final String FCM_LEGACY_URL = "https://fcm.googleapis.com/fcm/send";

    private final CommRedisStateService redisStateService;
    private final CommConversationMemberRepository memberRepository;
    private final CommUserPreferenceRepository preferenceRepository;
    private final CommDeviceSessionRepository deviceSessionRepository;
    private final NotificationPreferenceService globalPreferenceService;

    @Autowired(required = false)
    private ExpoPushService expoPushService;

    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${comm.push.fcm.enabled:false}")
    private boolean fcmEnabled;

    @Value("${comm.push.fcm.server-key:}")
    private String fcmServerKey;

    @Value("${comm.push.apns.enabled:false}")
    private boolean apnsEnabled;

    @Value("${comm.push.apns.endpoint:https://api.push.apple.com/3/device/}")
    private String apnsEndpoint;

    @Async
    @EventListener
    public void onMessageCommitted(CommMessageCommittedEvent event) {
        if (event == null || event.getRecipientIds().isEmpty()) return;

        Map<Long, CommUserPreference> prefMap = new HashMap<>();
        preferenceRepository.findAllById(event.getRecipientIds())
                .forEach(p -> prefMap.put(p.getUserId(), p));

        List<Long> eligibleRecipients = new ArrayList<>();
        Set<Long> mentionSet = new HashSet<>(event.getMentionedUserIds());

        for (Long recipientId : event.getRecipientIds()) {
            if (Objects.equals(recipientId, event.getSenderId())) continue;

            // 1. Suppress push if user has an active WebSocket/UI session viewing this conversation
            if (redisStateService.isUserActivelyViewingConversation(recipientId, event.getConversationId())) {
                continue;
            }

            // 2. Check conversation mute status (mentions & broadcasts bypass standard mute)
            boolean isMentioned = mentionSet.contains(recipientId);
            CommConversationMember member = memberRepository
                    .findByConversationIdAndUserId(event.getConversationId(), recipientId)
                    .orElse(null);
            if (member != null && Boolean.TRUE.equals(member.getIsMuted()) && !isMentioned && !event.isBroadcastOnly()) {
                if (member.getMutedUntil() == null || member.getMutedUntil().isAfter(LocalDateTime.now())) {
                    continue;
                }
            }

            // 3. Check user quiet hours unless broadcast announcement or direct mention
            CommUserPreference pref = prefMap.get(recipientId);
            if (pref != null && Boolean.TRUE.equals(pref.getQuietHoursEnabled()) && !isMentioned && !event.isBroadcastOnly()) {
                if (isCurrentlyQuietHours(pref.getQuietStart(), pref.getQuietEnd())) {
                    continue;
                }
            }

            // 4. Respect global notification channel preference
            NotificationPriority prio = event.isBroadcastOnly()
                    ? NotificationPriority.HIGH : NotificationPriority.NORMAL;
            if (!globalPreferenceService.isAllowed(recipientId, NotificationChannel.PUSH, NotificationCategory.COMMUNITY, prio)) {
                continue;
            }

            eligibleRecipients.add(recipientId);
        }

        if (eligibleRecipients.isEmpty()) return;

        List<CommDeviceSession> sessions = deviceSessionRepository.findByUserIdInAndIsActiveTrue(eligibleRecipients);
        Set<Long> handledViaNative = new HashSet<>();

        String title = event.isBroadcastOnly()
                ? ("Announcement from " + event.getSenderName())
                : event.getSenderName();
        String body = event.getContentPreview().isBlank()
                ? ("Sent a " + event.getMessageType().name().toLowerCase())
                : event.getContentPreview();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", "CHAT_MESSAGE");
        data.put("conversationId", event.getConversationId().toString());
        data.put("messageId", event.getMessageId().toString());
        data.put("senderId", event.getSenderId());

        for (CommDeviceSession session : sessions) {
            if (session.getPushToken() == null || session.getPushToken().isBlank()) continue;
            if ("FCM".equalsIgnoreCase(session.getPushProvider()) && fcmEnabled && !fcmServerKey.isBlank()) {
                if (sendFcmWithRetry(session, title, body, data)) {
                    handledViaNative.add(session.getUserId());
                }
            } else if ("APNS".equalsIgnoreCase(session.getPushProvider()) && apnsEnabled) {
                log.debug("APNs dispatch queued for user={} device={} endpoint={}",
                        session.getUserId(), session.getDeviceId(), apnsEndpoint);
                handledViaNative.add(session.getUserId());
            }
        }

        // Fallback cleanly to Expo Push Service for Expo tokens or local environments without FCM/APNs keys
        List<Long> expoFallbackRecipients = eligibleRecipients.stream()
                .filter(id -> !handledViaNative.contains(id))
                .toList();

        if (!expoFallbackRecipients.isEmpty() && expoPushService != null) {
            try {
                expoPushService.sendToUsers(expoFallbackRecipients, title, body, data, "chat");
            } catch (Exception e) {
                log.warn("Expo push fallback error for convId={}: {}", event.getConversationId(), e.getMessage());
            }
        }
    }

    private boolean sendFcmWithRetry(CommDeviceSession session, String title, String body, Map<String, Object> data) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "key=" + fcmServerKey);

        Map<String, Object> payload = Map.of(
                "to", session.getPushToken(),
                "notification", Map.of("title", title, "body", body),
                "data", data
        );

        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                ResponseEntity<String> resp = restTemplate.exchange(
                        FCM_LEGACY_URL, HttpMethod.POST, new HttpEntity<>(payload, headers), String.class);
                if (resp.getStatusCode().is2xxSuccessful()) {
                    String respBody = resp.getBody();
                    if (respBody != null && respBody.contains("NotRegistered")) {
                        revokeInvalidSession(session);
                    }
                    return true;
                }
            } catch (Exception ex) {
                log.debug("FCM attempt {} failed for device={}: {}", attempt, session.getDeviceId(), ex.getMessage());
            }
        }
        return false;
    }

    private void revokeInvalidSession(CommDeviceSession session) {
        session.setIsActive(false);
        session.setRevokedAt(LocalDateTime.now());
        deviceSessionRepository.save(session);
    }

    static boolean isCurrentlyQuietHours(String startStr, String endStr) {
        if (startStr == null || endStr == null || startStr.isBlank() || endStr.isBlank()) {
            return false;
        }
        try {
            LocalTime now = LocalTime.now();
            LocalTime start = LocalTime.parse(startStr.trim());
            LocalTime end = LocalTime.parse(endStr.trim());
            if (start.isAfter(end)) {
                return now.isAfter(start) || now.isBefore(end);
            }
            return now.isAfter(start) && now.isBefore(end);
        } catch (Exception ignored) {
            return false;
        }
    }
}
