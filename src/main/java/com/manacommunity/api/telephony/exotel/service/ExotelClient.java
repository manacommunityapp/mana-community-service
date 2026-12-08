package com.manacommunity.api.telephony.exotel.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.manacommunity.api.resilience.GatewayCircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;

/**
 * Places real phone calls through the Exotel Voice API.
 *
 * <p>A call is reported as placed only when Exotel returns a call SID. When credentials are
 * missing the result says so; nothing here invents a call.
 */
@Slf4j
@Component
public class ExotelClient {

    public static final String NOT_CONFIGURED = "NOT_CONFIGURED";
    public static final String FAILED = "FAILED";

    public record CallResult(boolean placed, String callSid, String status, String error) {
        static CallResult notConfigured(String reason) {
            return new CallResult(false, null, NOT_CONFIGURED, reason);
        }

        static CallResult failed(String reason) {
            return new CallResult(false, null, FAILED, reason);
        }
    }

    private final RestClient.Builder restClientBuilder;
    private final GatewayCircuitBreaker circuitBreaker = new GatewayCircuitBreaker(
            "exotel-voice", 6, 50.0, Duration.ofSeconds(30), 2, Clock.systemUTC());

    @Value("${app.exotel.enabled:false}")
    private boolean enabled;
    @Value("${app.exotel.account-sid:}")
    private String accountSid;
    @Value("${app.exotel.api-key:}")
    private String apiKey;
    @Value("${app.exotel.api-token:}")
    private String apiToken;
    @Value("${app.exotel.base-url:https://api.exotel.com}")
    private String baseUrl;
    @Value("${app.exotel.caller-id:}")
    private String callerId;
    /** Exotel applet URL that plays the approval prompt, e.g. http://my.exotel.com/{sid}/exoml/start_voice/{appId}. */
    @Value("${app.exotel.ivr-flow-url:}")
    private String ivrFlowUrl;

    @Autowired
    public ExotelClient(RestClient.Builder restClientBuilder) {
        this.restClientBuilder = restClientBuilder;
    }

    /** True when a two-party bridge call can be placed. */
    public boolean canBridge() {
        return enabled && hasText(accountSid) && hasText(apiKey) && hasText(apiToken) && hasText(callerId);
    }

    /** True when an automated (IVR) call can be placed to one person. */
    public boolean canRunIvr() {
        return canBridge() && hasText(ivrFlowUrl);
    }

    /** Rings {@code from}, then connects them to {@code to}, showing both the virtual caller ID. */
    public CallResult bridge(String from, String to, String virtualNumber, String reference) {
        if (!canBridge()) {
            return CallResult.notConfigured("Exotel is not enabled or credentials are missing");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("From", from);
        form.add("To", to);
        form.add("CallerId", hasText(virtualNumber) ? virtualNumber : callerId);
        return connect(form, reference);
    }

    /** Rings one person and runs the configured IVR flow. */
    public CallResult ivrCall(String phone, String reference) {
        if (!canRunIvr()) {
            return CallResult.notConfigured("Exotel IVR is not configured (app.exotel.ivr-flow-url and credentials)");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("From", phone);
        form.add("CallerId", callerId);
        form.add("Url", ivrFlowUrl);
        return connect(form, reference);
    }

    private CallResult connect(MultiValueMap<String, String> form, String reference) {
        if (hasText(reference)) {
            form.add("CustomField", reference);
        }
        try {
            return circuitBreaker.execute(() -> {
                try {
                    JsonNode body = restClientBuilder.clone()
                            .baseUrl(baseUrl)
                            .build()
                            .post()
                            .uri("/v1/Accounts/{sid}/Calls/connect.json", accountSid)
                            .headers(h -> h.setBasicAuth(apiKey, apiToken))
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .body(form)
                            .retrieve()
                            .body(JsonNode.class);
                    String sid = body == null ? "" : body.path("Call").path("Sid").asText("");
                    if (sid.isBlank()) {
                        return CallResult.failed("Exotel response did not contain a call SID");
                    }
                    return new CallResult(true, sid, body.path("Call").path("Status").asText("queued").toUpperCase(), null);
                } catch (HttpClientErrorException ex) {
                    throw new GatewayCircuitBreaker.ClientBusinessException(ex.getMessage());
                }
            });
        } catch (GatewayCircuitBreaker.CircuitOpenException e) {
            log.warn("Exotel circuit breaker OPEN — failing fast: {}", e.getMessage());
            return CallResult.failed("Exotel telephony temporarily unavailable (circuit open)");
        } catch (GatewayCircuitBreaker.ClientBusinessException e) {
            log.error("Exotel client error (4xx): {}", e.getMessage());
            return CallResult.failed(e.getMessage());
        } catch (Exception e) {
            log.error("Exotel call request failed: {}", e.getMessage());
            return CallResult.failed(e.getMessage());
        }
    }

    public GatewayCircuitBreaker.State getCircuitState() {
        return circuitBreaker.getState();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
