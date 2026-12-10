package com.manacommunity.api.unit.notification.orchestrator;

import com.manacommunity.api.childsecurity.entity.EscalationLog;
import com.manacommunity.api.childsecurity.repository.EscalationLogRepository;
import com.manacommunity.api.controller.SmsWebhookController;
import com.manacommunity.api.notification.config.SmsProperties;
import com.manacommunity.api.notification.entity.SmsMessage;
import com.manacommunity.api.notification.entity.SmsTemplate;
import com.manacommunity.api.notification.enums.SmsLanguage;
import com.manacommunity.api.notification.enums.SmsStatus;
import com.manacommunity.api.notification.orchestrator.NotificationAuditLog;
import com.manacommunity.api.notification.orchestrator.NotificationAuditLogRepository;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStatus;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationChannel;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.NotificationProviderReadinessService;
import com.manacommunity.api.notification.repository.SmsDeliveryEventRepository;
import com.manacommunity.api.notification.repository.SmsMessageRepository;
import com.manacommunity.api.notification.repository.SmsTemplateRepository;
import com.manacommunity.api.notification.webhook.TwilioWebhookVerifier;
import com.manacommunity.api.telephony.exotel.entity.ExotelCallSession;
import com.manacommunity.api.telephony.exotel.repository.ExotelCallSessionRepository;
import com.manacommunity.api.telephony.exotel.service.ExotelClient;
import com.manacommunity.api.telephony.exotel.service.ExotelTelephonyService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.visitor.entity.VisitorAuditLog;
import com.manacommunity.api.visitor.repository.VisitorAuditLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProviderDeliveryAndReadinessTest {

    @Test
    @DisplayName("Provider readiness highlights missing Exotel, SMS templates, and Meta WhatsApp live config")
    void readinessReportsMissingLiveConfigurationAndTemplates() {
        ExotelClient exotelClient = new ExotelClient(RestClient.builder());
        SmsProperties smsProps = new SmsProperties();
        smsProps.setEnabled(false);
        smsProps.setProvider("MOCK");
        SmsTemplateRepository templateRepo = mock(SmsTemplateRepository.class);
        when(templateRepo.findActiveByCodeAndLanguage("SAFETY_ALERT", SmsLanguage.EN)).thenReturn(Optional.empty());
        when(templateRepo.findActiveByCodeAndLanguage("GENERIC_NOTIFICATION", SmsLanguage.EN)).thenReturn(Optional.empty());

        NotificationProviderReadinessService readiness =
                new NotificationProviderReadinessService(exotelClient, smsProps, templateRepo);
        ReflectionTestUtils.setField(readiness, "whatsappProvider", "MOCK");

        var report = readiness.evaluate();
        assertThat(report.allLiveChannelsConfigured()).isFalse();
        assertThat(report.exotel().ivrConfigured()).isFalse();
        assertThat(report.exotel().missingConfig()).contains("EXOTEL_ENABLED=true", "EXOTEL_IVR_FLOW_URL");
        assertThat(report.sms().liveProviderConfigured()).isFalse();
        assertThat(report.sms().missingTemplates()).containsExactly("SAFETY_ALERT", "GENERIC_NOTIFICATION");
        assertThat(report.whatsapp().liveProviderConfigured()).isFalse();
        assertThat(report.whatsapp().missingConfig()).contains("WHATSAPP_PROVIDER=META", "WHATSAPP_PHONE_NUMBER_ID");
    }

    @Test
    @DisplayName("Provider readiness reports allLiveChannelsConfigured when live providers and SMS templates exist")
    void readinessReportsConfiguredWhenAllLiveConfigPresent() {
        ExotelClient exotelClient = new ExotelClient(RestClient.builder());
        ReflectionTestUtils.setField(exotelClient, "enabled", true);
        ReflectionTestUtils.setField(exotelClient, "accountSid", "acme");
        ReflectionTestUtils.setField(exotelClient, "apiKey", "key");
        ReflectionTestUtils.setField(exotelClient, "apiToken", "tok");
        ReflectionTestUtils.setField(exotelClient, "callerId", "+918040000000");
        ReflectionTestUtils.setField(exotelClient, "ivrFlowUrl", "https://my.exotel.test/flow");

        SmsProperties smsProps = new SmsProperties();
        smsProps.setEnabled(true);
        smsProps.setProvider("TWILIO");
        smsProps.setAccountSid("AC123");
        smsProps.setAuthToken("secret");
        smsProps.setFromNumber("+15550001");

        SmsTemplateRepository templateRepo = mock(SmsTemplateRepository.class);
        when(templateRepo.findActiveByCodeAndLanguage("SAFETY_ALERT", SmsLanguage.EN))
                .thenReturn(Optional.of(new SmsTemplate()));
        when(templateRepo.findActiveByCodeAndLanguage("GENERIC_NOTIFICATION", SmsLanguage.EN))
                .thenReturn(Optional.of(new SmsTemplate()));

        NotificationProviderReadinessService readiness =
                new NotificationProviderReadinessService(exotelClient, smsProps, templateRepo);
        ReflectionTestUtils.setField(readiness, "exotelEnabled", true);
        ReflectionTestUtils.setField(readiness, "exotelAccountSid", "acme");
        ReflectionTestUtils.setField(readiness, "exotelApiKey", "key");
        ReflectionTestUtils.setField(readiness, "exotelApiToken", "tok");
        ReflectionTestUtils.setField(readiness, "exotelCallerId", "+918040000000");
        ReflectionTestUtils.setField(readiness, "exotelIvrFlowUrl", "https://my.exotel.test/flow");
        ReflectionTestUtils.setField(readiness, "exotelWebhookToken", "wh-tok");
        ReflectionTestUtils.setField(readiness, "whatsappProvider", "META");
        ReflectionTestUtils.setField(readiness, "whatsappPhoneNumberId", "123456");
        ReflectionTestUtils.setField(readiness, "whatsappAccessToken", "meta-token");
        ReflectionTestUtils.setField(readiness, "whatsappAppSecret", "app-secret");
        ReflectionTestUtils.setField(readiness, "whatsappVerifyToken", "verify-tok");

        var report = readiness.evaluate();
        assertThat(report.allLiveChannelsConfigured()).isTrue();
        assertThat(report.exotel().ivrConfigured()).isTrue();
        assertThat(report.sms().liveProviderConfigured()).isTrue();
        assertThat(report.sms().missingTemplates()).isEmpty();
        assertThat(report.whatsapp().liveProviderConfigured()).isTrue();
    }

    @Test
    @DisplayName("Twilio SMS webhook reconciles NotificationAuditLog from QUEUED/ACCEPTED to DELIVERED or FAILED")
    void smsWebhookReconcilesNotificationAuditLog() {
        TwilioWebhookVerifier verifier = mock(TwilioWebhookVerifier.class);
        SmsDeliveryEventRepository eventRepo = mock(SmsDeliveryEventRepository.class);
        SmsMessageRepository smsRepo = mock(SmsMessageRepository.class);
        NotificationAuditLogRepository auditRepo = mock(NotificationAuditLogRepository.class);

        when(verifier.verify(any(), any(), any())).thenReturn(true);
        when(eventRepo.existsByProviderMessageIdAndEventType(any(), any())).thenReturn(false);

        SmsMessage smsMsg = SmsMessage.builder().id(55L).providerMessageId("SM_123").status(SmsStatus.SENT).build();
        when(smsRepo.findByProviderMessageId("SM_123")).thenReturn(Optional.of(smsMsg));

        NotificationAuditLog audit = NotificationAuditLog.builder()
                .id(77L)
                .notificationId("NOTIF-ABC")
                .user(AppUser.builder().id(1L).build())
                .category(NotificationCategory.EMERGENCY_SOS)
                .channel(NotificationChannel.SMS)
                .priority(NotificationPriority.CRITICAL)
                .title("SOS")
                .status(DeliveryStatus.QUEUED)
                .providerMessageId("55")
                .build();
        when(auditRepo.findByProviderMessageId("SM_123")).thenReturn(List.of());
        when(auditRepo.findByProviderMessageId("55")).thenReturn(List.of(audit));

        SmsWebhookController controller = new SmsWebhookController(verifier, eventRepo, smsRepo);
        ReflectionTestUtils.setField(controller, "auditLogRepository", auditRepo);

        HttpServletRequest req = new MockHttpServletRequest();
        controller.handleWebhook("sig", Map.of("MessageSid", "SM_123", "MessageStatus", "delivered"), req);

        assertThat(smsMsg.getStatus()).isEqualTo(SmsStatus.DELIVERED);
        assertThat(audit.getStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(audit.getDeliveredAt()).isNotNull();
        verify(auditRepo).save(audit);
    }

    @Test
    @DisplayName("Exotel status webhook updates child-security EscalationLog and visitor audit trail")
    void exotelCallbackReconcilesEscalationAndVisitorLogs() {
        ExotelCallSessionRepository callRepo = mock(ExotelCallSessionRepository.class);
        EscalationLogRepository escRepo = mock(EscalationLogRepository.class);
        VisitorAuditLogRepository visitorAuditRepo = mock(VisitorAuditLogRepository.class);

        ExotelCallSession existingSession = ExotelCallSession.builder()
                .callSid("EXO-SID-9")
                .fromNumber("+9111")
                .toNumber("+9122")
                .status("QUEUED")
                .build();
        when(callRepo.findByCallSid("EXO-SID-9")).thenReturn(Optional.of(existingSession));
        when(callRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        EscalationLog esc = EscalationLog.builder()
                .id(31L)
                .ivrCallSid("EXO-SID-9")
                .outcome(EscalationLog.EscalationOutcome.PENDING)
                .build();
        when(escRepo.findFirstByIvrCallSidOrderByIdDesc("EXO-SID-9")).thenReturn(Optional.of(esc));

        ExotelTelephonyService svc = new ExotelTelephonyService(callRepo);
        svc.setEscalationLogRepository(escRepo);
        svc.setVisitorAuditLogRepository(visitorAuditRepo);

        svc.handleStatusCallback(Map.of(
                "CallSid", "EXO-SID-9",
                "Status", "no-answer",
                "CustomField", "visitor:404"
        ), null);

        assertThat(esc.getOutcome()).isEqualTo(EscalationLog.EscalationOutcome.NO_RESPONSE);
        assertThat(esc.getRemarks()).contains("NO-ANSWER");
        verify(escRepo).save(esc);
        verify(visitorAuditRepo).save(argThat((VisitorAuditLog v) ->
                v.getVisitorPassId().equals(404L) && "RESIDENT_CALL_NO_ANSWER".equals(v.getAction())));
    }
}
