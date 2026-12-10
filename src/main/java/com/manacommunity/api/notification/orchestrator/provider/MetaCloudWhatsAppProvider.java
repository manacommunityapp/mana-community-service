package com.manacommunity.api.notification.orchestrator.provider;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.WhatsAppTemplateRequest;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.WhatsAppTemplateResponse;
import com.manacommunity.api.notification.orchestrator.WhatsAppDeliveryLog;
import com.manacommunity.api.notification.orchestrator.WhatsAppDeliveryLogRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Sends pre-approved WhatsApp templates through the Meta WhatsApp Cloud API.
 * Enable with {@code app.whatsapp.provider=META}. A message counts as accepted only when Meta
 * returns a message id; delivery itself is confirmed later by webhook.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.whatsapp.provider", havingValue = "META")
public class MetaCloudWhatsAppProvider implements WhatsAppProvider {

    /** Body placeholders are positional in Meta templates; title and body always come first. */
    private static final List<String> LEADING_PARAMETERS = List.of("title", "body");

    private final WhatsAppDeliveryLogRepository waLogRepository;
    private final RestClient restClient;
    private final String phoneNumberId;
    private final String accessToken;
    private final String languageCode;

    public MetaCloudWhatsAppProvider(
            WhatsAppDeliveryLogRepository waLogRepository,
            RestClient.Builder restClientBuilder,
            @Value("${app.whatsapp.base-url:https://graph.facebook.com/v20.0}") String baseUrl,
            @Value("${app.whatsapp.phone-number-id:}") String phoneNumberId,
            @Value("${app.whatsapp.access-token:}") String accessToken,
            @Value("${app.whatsapp.language-code:en}") String languageCode) {
        this.waLogRepository = waLogRepository;
        this.restClient = restClientBuilder.clone().baseUrl(baseUrl).build();
        this.phoneNumberId = phoneNumberId;
        this.accessToken = accessToken;
        this.languageCode = languageCode;
    }

    @Override
    public WhatsAppTemplateResponse sendTemplateMessage(WhatsAppTemplateRequest request) {
        if (phoneNumberId.isBlank() || accessToken.isBlank()) {
            return record(request, null, "app.whatsapp.phone-number-id or access-token is missing");
        }
        try {
            JsonNode response = restClient.post()
                    .uri("/{id}/messages", phoneNumberId)
                    .headers(h -> h.setBearerAuth(accessToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload(request))
                    .retrieve()
                    .body(JsonNode.class);
            String id = response == null ? "" : response.path("messages").path(0).path("id").asText("");
            return id.isBlank()
                    ? record(request, null, "Meta response did not contain a message id")
                    : record(request, id, null);
        } catch (Exception e) {
            log.error("WhatsApp template '{}' failed: {}", request.getTemplateName(), e.getMessage());
            return record(request, null, e.getMessage());
        }
    }

    private Map<String, Object> payload(WhatsAppTemplateRequest request) {
        Map<String, String> params = request.getParameters() == null ? Map.of() : request.getParameters();
        List<Map<String, String>> values = new ArrayList<>();
        params.entrySet().stream()
                .sorted(Comparator
                        .comparingInt((Map.Entry<String, String> e) -> {
                            int i = LEADING_PARAMETERS.indexOf(e.getKey());
                            return i < 0 ? LEADING_PARAMETERS.size() : i;
                        })
                        .thenComparing(Map.Entry::getKey))
                .forEach(e -> values.add(Map.of("type", "text", "text", e.getValue())));
        return Map.of(
                "messaging_product", "whatsapp",
                "to", request.getRecipientPhone().replaceAll("[^0-9]", ""),
                "type", "template",
                "template", Map.of(
                        "name", request.getTemplateName(),
                        "language", Map.of("code", languageCode),
                        "components", List.of(Map.of("type", "body", "parameters", values))));
    }

    private WhatsAppTemplateResponse record(WhatsAppTemplateRequest request, String messageId, String error) {
        String status = messageId != null ? "ACCEPTED" : "FAILED";
        waLogRepository.save(WhatsAppDeliveryLog.builder()
                .recipientPhone(request.getRecipientPhone())
                .templateName(request.getTemplateName())
                .parametersJson(request.getParameters() != null ? request.getParameters().toString() : "{}")
                .status(status)
                .providerMessageId(messageId)
                .errorMessage(error)
                .build());
        return WhatsAppTemplateResponse.builder()
                .success(messageId != null)
                .providerMessageId(messageId)
                .status(status)
                .build();
    }
}
