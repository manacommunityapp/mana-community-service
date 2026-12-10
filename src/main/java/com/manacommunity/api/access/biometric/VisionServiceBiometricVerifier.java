package com.manacommunity.api.access.biometric;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTTP client calling mana-community-vision-service for OpenCV-backed face extraction,
 * passive anti-spoof liveness, mask screening, and cosine template matching.
 * Remains disabled (fail-closed 503) unless explicitly enabled in configuration.
 */
@Slf4j
@Component
public class VisionServiceBiometricVerifier implements TrustedBiometricVerifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final boolean enabled;
    private final String visionServiceUrl;
    private final String visionServiceKey;
    private final HttpClient httpClient;

    public VisionServiceBiometricVerifier(
            @Value("${mana.biometric.verifier.enabled:false}") boolean enabled,
            @Value("${mana.biometric.verifier.vision-service-url:}") String visionServiceUrl,
            @Value("${mana.biometric.verifier.vision-service-key:}") String visionServiceKey) {
        this.enabled = enabled;
        this.visionServiceUrl = visionServiceUrl == null ? "" : visionServiceUrl.trim().replaceAll("/+$", "");
        this.visionServiceKey = visionServiceKey == null ? "" : visionServiceKey.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Override
    public boolean isConfigured() {
        return enabled && !visionServiceUrl.isBlank();
    }

    @Override
    public ExtractResult extractEmbedding(String faceImageBase64) {
        requireConfigured();
        try {
            Map<String, Object> body = Map.of("face_image_base64", faceImageBase64);
            JsonNode root = post("/api/v1/vision/turnstile/extract", body);
            List<Double> embedding = new ArrayList<>();
            if (root.has("embedding") && root.get("embedding").isArray()) {
                for (JsonNode n : root.get("embedding")) {
                    embedding.add(n.asDouble());
                }
            }
            return new ExtractResult(
                    root.path("success").asBoolean(false),
                    root.path("face_detected").asBoolean(false),
                    root.path("is_live").asBoolean(false),
                    decimalOrZero(root.path("liveness_score")),
                    root.path("spoof_detected").asBoolean(false),
                    root.path("mask_detected").asBoolean(false),
                    embedding,
                    root.path("embedding_hash").isNull() ? null : root.path("embedding_hash").asText(null),
                    root.path("message").asText("")
            );
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.error("Biometric vision extract call failed: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Biometric vision service unavailable");
        }
    }

    @Override
    public MatchResult matchFace(String faceImageBase64, String turnstileIdentifier, List<EnrolledCandidate> candidates) {
        requireConfigured();
        try {
            List<Map<String, Object>> candidatePayload = new ArrayList<>();
            for (EnrolledCandidate c : candidates) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("candidate_id", c.candidateId());
                row.put("user_id", c.userId());
                row.put("person_name", c.personName());
                row.put("person_type", c.personType());
                row.put("unit_number", c.unitNumber());
                row.put("embedding", c.embedding());
                candidatePayload.add(row);
            }

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("face_image_base64", faceImageBase64);
            body.put("turnstile_id", turnstileIdentifier);
            body.put("candidates", candidatePayload);

            JsonNode root = post("/api/v1/vision/turnstile/match", body);
            return new MatchResult(
                    root.path("verified").asBoolean(false),
                    root.path("face_detected").asBoolean(false),
                    root.path("candidate_id").isNull() ? null : root.path("candidate_id").asText(null),
                    root.path("user_id").isNull() ? null : root.path("user_id").asLong(),
                    root.path("user_name").isNull() ? null : root.path("user_name").asText(null),
                    root.path("user_type").isNull() ? null : root.path("user_type").asText(null),
                    root.path("unit_number").isNull() ? null : root.path("unit_number").asText(null),
                    decimalOrZero(root.path("confidence")),
                    root.path("is_live").asBoolean(false),
                    decimalOrZero(root.path("liveness_score")),
                    root.path("spoof_detected").asBoolean(false),
                    root.path("mask_detected").asBoolean(false),
                    root.path("gate_action").asText("DENY"),
                    root.path("message").asText("Verification failed")
            );
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.error("Biometric vision match call failed: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Biometric vision service unavailable");
        }
    }

    private JsonNode post(String path, Object payload) throws Exception {
        String json = MAPPER.writeValueAsString(payload);
        HttpRequest.Builder req = HttpRequest.newBuilder()
                .uri(URI.create(visionServiceUrl + path))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (!visionServiceKey.isBlank()) {
            req.header("X-Vision-Service-Key", visionServiceKey);
        }
        HttpResponse<String> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Vision service returned status " + resp.statusCode());
        }
        return MAPPER.readTree(resp.body());
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Trusted biometric matching and device attestation are not configured");
        }
    }

    private static BigDecimal decimalOrZero(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return BigDecimal.ZERO;
        return BigDecimal.valueOf(node.asDouble(0.0));
    }
}
