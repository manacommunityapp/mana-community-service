package com.manacommunity.api.notification.orchestrator;

import com.manacommunity.api.notification.config.SmsProperties;
import com.manacommunity.api.notification.enums.SmsLanguage;
import com.manacommunity.api.notification.repository.SmsTemplateRepository;
import com.manacommunity.api.telephony.exotel.service.ExotelClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Reports whether external notification & telephony providers (Exotel voice, SMS + templates,
 * Meta WhatsApp Cloud API) have live configuration present, without exposing secrets.
 */
@Service
public class NotificationProviderReadinessService {

    public static final List<String> REQUIRED_SMS_TEMPLATES = List.of("SAFETY_ALERT", "GENERIC_NOTIFICATION");
    public static final String DEFAULT_WHATSAPP_TEMPLATE = "community_alert";

    public record ExotelReadiness(
            boolean enabled,
            boolean bridgeConfigured,
            boolean ivrConfigured,
            boolean webhookTokenConfigured,
            List<String> missingConfig
    ) {}

    public record SmsReadiness(
            boolean enabled,
            String provider,
            boolean liveProviderConfigured,
            boolean webhookSecretConfigured,
            List<String> requiredTemplates,
            List<String> missingTemplates,
            List<String> missingConfig
    ) {}

    public record WhatsAppReadiness(
            String provider,
            boolean liveProviderConfigured,
            boolean webhookSignatureConfigured,
            boolean webhookVerifyTokenConfigured,
            String defaultTemplateName,
            List<String> missingConfig
    ) {}

    public record ProviderReadinessReport(
            boolean allLiveChannelsConfigured,
            ExotelReadiness exotel,
            SmsReadiness sms,
            WhatsAppReadiness whatsapp,
            String deliverySemanticsNote
    ) {}

    private final ExotelClient exotelClient;
    private final SmsProperties smsProperties;
    private final SmsTemplateRepository smsTemplateRepository;

    @Value("${app.exotel.enabled:false}")
    private boolean exotelEnabled;
    @Value("${app.exotel.account-sid:}")
    private String exotelAccountSid;
    @Value("${app.exotel.api-key:}")
    private String exotelApiKey;
    @Value("${app.exotel.api-token:}")
    private String exotelApiToken;
    @Value("${app.exotel.caller-id:}")
    private String exotelCallerId;
    @Value("${app.exotel.ivr-flow-url:}")
    private String exotelIvrFlowUrl;
    @Value("${app.exotel.webhook-token:}")
    private String exotelWebhookToken;

    @Value("${app.whatsapp.provider:MOCK}")
    private String whatsappProvider;
    @Value("${app.whatsapp.phone-number-id:}")
    private String whatsappPhoneNumberId;
    @Value("${app.whatsapp.access-token:}")
    private String whatsappAccessToken;
    @Value("${whatsapp.cloud.app-secret:}")
    private String whatsappAppSecret;
    @Value("${whatsapp.cloud.verify-token:}")
    private String whatsappVerifyToken;

    @Autowired
    public NotificationProviderReadinessService(
            ExotelClient exotelClient,
            SmsProperties smsProperties,
            SmsTemplateRepository smsTemplateRepository) {
        this.exotelClient = exotelClient;
        this.smsProperties = smsProperties;
        this.smsTemplateRepository = smsTemplateRepository;
    }

    public ProviderReadinessReport evaluate() {
        ExotelReadiness exotel = evaluateExotel();
        SmsReadiness sms = evaluateSms();
        WhatsAppReadiness wa = evaluateWhatsApp();

        boolean allLive = exotel.ivrConfigured()
                && sms.liveProviderConfigured() && sms.missingTemplates().isEmpty()
                && wa.liveProviderConfigured();

        return new ProviderReadinessReport(
                allLive,
                exotel,
                sms,
                wa,
                "ACCEPTED/QUEUED means handed off to provider or queue; confirmed device delivery requires provider status webhooks."
        );
    }

    private ExotelReadiness evaluateExotel() {
        List<String> missing = new ArrayList<>();
        if (!exotelEnabled) missing.add("EXOTEL_ENABLED=true");
        if (!hasText(exotelAccountSid)) missing.add("EXOTEL_ACCOUNT_SID");
        if (!hasText(exotelApiKey)) missing.add("EXOTEL_API_KEY");
        if (!hasText(exotelApiToken)) missing.add("EXOTEL_API_TOKEN");
        if (!hasText(exotelCallerId)) missing.add("EXOTEL_CALLER_ID");
        if (!hasText(exotelIvrFlowUrl)) missing.add("EXOTEL_IVR_FLOW_URL");
        if (!hasText(exotelWebhookToken)) missing.add("EXOTEL_WEBHOOK_TOKEN");

        boolean bridgeReady = exotelClient != null && exotelClient.canBridge();
        boolean ivrReady = exotelClient != null && exotelClient.canRunIvr();
        return new ExotelReadiness(exotelEnabled, bridgeReady, ivrReady, hasText(exotelWebhookToken), List.copyOf(missing));
    }

    private SmsReadiness evaluateSms() {
        List<String> missing = new ArrayList<>();
        String provider = smsProperties != null && smsProperties.getProvider() != null
                ? smsProperties.getProvider().trim().toUpperCase() : "MOCK";
        boolean enabled = smsProperties != null && smsProperties.isEnabled();
        if (!enabled) missing.add("SMS_ENABLED=true");
        if ("MOCK".equals(provider)) missing.add("SMS_PROVIDER (non-MOCK e.g. TWILIO)");

        boolean hasSid = smsProperties != null && hasText(smsProperties.getAccountSid());
        boolean hasToken = smsProperties != null && hasText(smsProperties.getAuthToken());
        boolean hasFrom = smsProperties != null && hasText(smsProperties.getFromNumber());
        if (!hasSid) missing.add("TWILIO_ACCOUNT_SID");
        if (!hasToken) missing.add("TWILIO_AUTH_TOKEN");
        if (!hasFrom) missing.add("TWILIO_FROM_NUMBER");

        List<String> missingTemplates = new ArrayList<>();
        for (String code : REQUIRED_SMS_TEMPLATES) {
            boolean found = smsTemplateRepository != null
                    && smsTemplateRepository.findActiveByCodeAndLanguage(code, SmsLanguage.EN).isPresent();
            if (!found) {
                missingTemplates.add(code);
            }
        }
        if (!missingTemplates.isEmpty()) {
            missing.add("ACTIVE_SMS_TEMPLATES(" + String.join(",", missingTemplates) + ")");
        }

        boolean liveReady = enabled && !"MOCK".equals(provider) && hasSid && hasToken && hasFrom;
        return new SmsReadiness(
                enabled,
                provider,
                liveReady,
                hasToken,
                REQUIRED_SMS_TEMPLATES,
                List.copyOf(missingTemplates),
                List.copyOf(missing)
        );
    }

    private WhatsAppReadiness evaluateWhatsApp() {
        List<String> missing = new ArrayList<>();
        String provider = whatsappProvider != null ? whatsappProvider.trim().toUpperCase() : "MOCK";
        boolean isMeta = "META".equals(provider);
        if (!isMeta) missing.add("WHATSAPP_PROVIDER=META");
        if (!hasText(whatsappPhoneNumberId)) missing.add("WHATSAPP_PHONE_NUMBER_ID");
        if (!hasText(whatsappAccessToken)) missing.add("WHATSAPP_ACCESS_TOKEN");
        if (!hasText(whatsappAppSecret)) missing.add("whatsapp.cloud.app-secret");
        if (!hasText(whatsappVerifyToken)) missing.add("whatsapp.cloud.verify-token");

        boolean liveReady = isMeta && hasText(whatsappPhoneNumberId) && hasText(whatsappAccessToken);
        return new WhatsAppReadiness(
                provider,
                liveReady,
                hasText(whatsappAppSecret),
                hasText(whatsappVerifyToken),
                DEFAULT_WHATSAPP_TEMPLATE,
                List.copyOf(missing)
        );
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
