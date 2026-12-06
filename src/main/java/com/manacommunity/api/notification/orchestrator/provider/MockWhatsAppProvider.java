package com.manacommunity.api.notification.orchestrator.provider;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.WhatsAppTemplateRequest;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.WhatsAppTemplateResponse;
import com.manacommunity.api.notification.orchestrator.WhatsAppDeliveryLog;
import com.manacommunity.api.notification.orchestrator.WhatsAppDeliveryLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;


/**
 * Stand-in used when no WhatsApp provider is configured. It records the attempt and reports
 * failure, so nothing upstream treats an unsent message as delivered.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.whatsapp.provider", havingValue = "MOCK", matchIfMissing = true)
@RequiredArgsConstructor
public class MockWhatsAppProvider implements WhatsAppProvider {

    private final WhatsAppDeliveryLogRepository waLogRepository;

    @Override
    public WhatsAppTemplateResponse sendTemplateMessage(WhatsAppTemplateRequest request) {
        log.warn("[MOCK-WHATSAPP] NOT SENT (no provider configured): template '{}' to phone '{}'", 
                request.getTemplateName(), request.getRecipientPhone());

        WhatsAppDeliveryLog deliveryLog = WhatsAppDeliveryLog.builder()
                .recipientPhone(request.getRecipientPhone())
                .templateName(request.getTemplateName())
                .parametersJson(request.getParameters() != null ? request.getParameters().toString() : "{}")
                .status("SIMULATED")
                .errorMessage("No WhatsApp provider configured")
                .build();

        waLogRepository.save(deliveryLog);

        return WhatsAppTemplateResponse.builder()
                .success(false)
                .status("SIMULATED")
                .build();
    }
}
