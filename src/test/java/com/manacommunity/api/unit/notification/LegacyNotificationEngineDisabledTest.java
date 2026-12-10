package com.manacommunity.api.unit.notification;

import com.manacommunity.api.notification.adapter.EmailChannelAdapter;
import com.manacommunity.api.notification.adapter.InAppChannelAdapter;
import com.manacommunity.api.notification.adapter.PushChannelAdapter;
import com.manacommunity.api.notification.adapter.SmsChannelAdapter;
import com.manacommunity.api.notification.adapter.WhatsAppChannelAdapter;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.enums.DeliveryStatus;
import com.manacommunity.api.notification.enums.NotificationCategory;
import com.manacommunity.api.notification.enums.NotificationChannel;
import com.manacommunity.api.notification.enums.NotificationPriority;
import com.manacommunity.api.notification.repository.DeviceTokenRepository;
import com.manacommunity.api.notification.repository.NotificationAttemptRepository;
import com.manacommunity.api.notification.repository.NotificationOutboxRepository;
import com.manacommunity.api.notification.scheduler.NotificationOutboxProcessor;
import com.manacommunity.api.notification.service.NotificationEngineService;
import com.manacommunity.api.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("removal")
@ExtendWith(MockitoExtension.class)
class LegacyNotificationEngineDisabledTest {

    @Mock private NotificationOutboxRepository outboxRepository;
    @Mock private NotificationAttemptRepository attemptRepository;
    @Mock private DeviceTokenRepository deviceTokenRepository;
    @Mock private JavaMailSender mailSender;

    @Test
    void legacyEngineAndAdaptersAreGatedOutOfProductionAndDisabledByDefault() {
        Class<?>[] legacyTypes = {
                NotificationEngineService.class,
                NotificationService.class,
                NotificationOutboxProcessor.class,
                SmsChannelAdapter.class,
                WhatsAppChannelAdapter.class,
                EmailChannelAdapter.class,
                PushChannelAdapter.class,
                InAppChannelAdapter.class
        };

        for (Class<?> clazz : legacyTypes) {
            Profile profile = clazz.getAnnotation(Profile.class);
            assertNotNull(profile, clazz.getSimpleName() + " must declare @Profile(\"!prod\")");
            assertArrayEquals(new String[]{"!prod"}, profile.value());

            ConditionalOnProperty cond = clazz.getAnnotation(ConditionalOnProperty.class);
            assertNotNull(cond, clazz.getSimpleName() + " must require explicit opt-in property");
            assertArrayEquals(new String[]{"app.notification.legacy-engine.enabled"}, cond.name());
            assertEquals("true", cond.havingValue());
            assertFalse(cond.matchIfMissing());
        }
    }

    @Test
    void syntheticAdaptersAndLegacyDispatchFailClosedWithoutRecordingSent() {
        NotificationOutbox outbox = new NotificationOutbox();
        outbox.setId(42L);
        outbox.setRecipientId(7L);
        outbox.setChannel(NotificationChannel.SMS);

        assertThrows(UnsupportedOperationException.class,
                () -> new SmsChannelAdapter().send(outbox, "t", "b"));
        assertThrows(UnsupportedOperationException.class,
                () -> new WhatsAppChannelAdapter().send(outbox, "t", "b"));
        assertThrows(UnsupportedOperationException.class,
                () -> new EmailChannelAdapter(mailSender).send(outbox, "t", "b"));
        assertThrows(UnsupportedOperationException.class,
                () -> new PushChannelAdapter(deviceTokenRepository).send(outbox, "t", "b"));

        when(outboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        NotificationEngineService engine = new NotificationEngineService(outboxRepository, attemptRepository);
        assertThrows(IllegalStateException.class, () -> engine.dispatch(outbox));
        assertEquals(DeliveryStatus.FAILED, outbox.getStatus());
        verify(attemptRepository).save(any());

        NotificationService legacyService = new NotificationService();
        assertThrows(IllegalStateException.class, () -> legacyService.send(
                new NotificationService.NotificationRequest(
                        7L, "TPL", List.of(NotificationChannel.SMS),
                        NotificationPriority.CRITICAL, NotificationCategory.EMERGENCY,
                        Map.of(), "dedup-1", 1L)));
    }
}
