package com.manacommunity.api.safety.alert;

import com.manacommunity.api.notification.dto.SendSmsRequest;
import com.manacommunity.api.notification.enums.MessageType;
import com.manacommunity.api.notification.enums.SmsLanguage;
import com.manacommunity.api.notification.enums.SmsPriority;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.ChannelDeliveryReport;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationResult;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStatus;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStrategy;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationChannel;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.notification.service.PhoneNumberService;
import com.manacommunity.api.notification.service.SmsService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Sends safety-critical alerts (SOS, child exit) over every channel that can reach a person.
 *
 * <p>Every method reports whether a provider actually accepted the message, so callers never
 * record an alert as sent when nothing left the server.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SafetyAlertDispatcher {

    private static final String SMS_TEMPLATE = "SAFETY_ALERT";

    private final UnifiedNotificationService notificationService;
    private final SmsService smsService;
    private final AppUserRepository userRepository;
    private final PhoneNumberService phoneNumberService;

    /** In-app, push and SMS to a registered user. Returns true if at least one channel accepted it. */
    public boolean alertUser(Long userId, NotificationCategory category, String title, String body,
                             Map<String, Object> data, String actionUrl) {
        // SMS goes in its own call: a failed SMS marks its transaction rollback-only and must not
        // take the in-app and push delivery down with it.
        boolean app = send(userId, category, title, body, data, actionUrl,
                List.of(NotificationChannel.IN_APP, NotificationChannel.PUSH));
        boolean sms = send(userId, category, title, body, data, actionUrl, List.of(NotificationChannel.SMS));
        return app || sms;
    }

    /** In-app and push, with SMS only when asked for. */
    public boolean alert(Long userId, NotificationCategory category, String title, String body,
                         Map<String, Object> data, String actionUrl, boolean alsoBySms) {
        if (alsoBySms) {
            return alertUser(userId, category, title, body, data, actionUrl);
        }
        return send(userId, category, title, body, data, actionUrl,
                List.of(NotificationChannel.IN_APP, NotificationChannel.PUSH));
    }

    private boolean send(Long userId, NotificationCategory category, String title, String body,
                         Map<String, Object> data, String actionUrl, List<NotificationChannel> channels) {
        try {
            UnifiedNotificationResult result = notificationService.orchestrate(UnifiedNotificationRequest.builder()
                    .recipientUserId(userId)
                    .category(category)
                    .priority(NotificationPriority.CRITICAL)
                    .strategy(DeliveryStrategy.ALL_CHANNELS)
                    .explicitChannels(channels)
                    .title(title)
                    .body(body)
                    .data(data)
                    .actionUrl(actionUrl)
                    .build());
            return result != null && result.getChannelReports() != null
                    && result.getChannelReports().stream().anyMatch(SafetyAlertDispatcher::accepted);
        } catch (Exception e) {
            log.error("Safety alert to user {} on {} failed: {}", userId, channels, e.getMessage());
            return false;
        }
    }

    /** SMS to a phone number that may not belong to any registered user. */
    public boolean alertPhone(String phone, String message) {
        if (phone == null || phone.isBlank()) {
            return false;
        }
        try {
            Long smsId = smsService.send(SendSmsRequest.builder()
                    .phoneNumber(phone)
                    .templateCode(SMS_TEMPLATE)
                    .variables(Map.of("message", message))
                    .priority(SmsPriority.HIGH)
                    .messageType(MessageType.SECURITY)
                    .language(SmsLanguage.EN)
                    .build());
            return smsId != null;
        } catch (Exception e) {
            log.error("Safety SMS to {} failed: {}", phoneNumberService.mask(phone), e.getMessage());
            return false;
        }
    }

    /** Looks a user up by phone, tolerating numbers stored with or without a country code. */
    public Optional<AppUser> findUserByPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return Optional.empty();
        }
        String trimmed = phone.replaceAll("[\\s\\-()]", "");
        Optional<AppUser> found = userRepository.findByPhone(trimmed);
        if (found.isPresent()) {
            return found;
        }
        if (trimmed.length() > 10) {
            found = userRepository.findByPhone(trimmed.substring(trimmed.length() - 10));
        }
        if (found.isPresent()) {
            return found;
        }
        try {
            return userRepository.findByPhone(phoneNumberService.normalize(trimmed));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static boolean accepted(ChannelDeliveryReport report) {
        return report.getStatus() == DeliveryStatus.DELIVERED
                || report.getStatus() == DeliveryStatus.READ
                || report.getStatus() == DeliveryStatus.ACCEPTED
                || report.getStatus() == DeliveryStatus.QUEUED;
    }
}
