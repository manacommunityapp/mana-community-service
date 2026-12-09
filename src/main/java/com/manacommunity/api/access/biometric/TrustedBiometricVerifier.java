package com.manacommunity.api.access.biometric;

import java.math.BigDecimal;
import java.util.List;

/**
 * Abstraction for server-side facial feature extraction, anti-spoofing liveness,
 * and 1:N biometric verification against enrolled community templates.
 */
public interface TrustedBiometricVerifier {

    boolean isConfigured();

    ExtractResult extractEmbedding(String faceImageBase64);

    MatchResult matchFace(String faceImageBase64, String turnstileIdentifier, List<EnrolledCandidate> candidates);

    record EnrolledCandidate(
            String candidateId,
            Long userId,
            String personName,
            String personType,
            String unitNumber,
            List<Double> embedding
    ) {
        public EnrolledCandidate(Long userId, String personName, String personType, String unitNumber, List<Double> embedding) {
            this("USER:" + userId, userId, personName, personType, unitNumber, embedding);
        }
    }

    record ExtractResult(
            boolean success,
            boolean faceDetected,
            boolean live,
            BigDecimal livenessScore,
            boolean spoofDetected,
            boolean maskDetected,
            List<Double> embedding,
            String embeddingHash,
            String message
    ) {}

    record MatchResult(
            boolean verified,
            boolean faceDetected,
            String candidateId,
            Long userId,
            String userName,
            String userType,
            String unitNumber,
            BigDecimal confidence,
            boolean live,
            BigDecimal livenessScore,
            boolean spoofDetected,
            boolean maskDetected,
            String gateAction,
            String message
    ) {
        public MatchResult(
                boolean verified,
                boolean faceDetected,
                Long userId,
                String userName,
                String userType,
                String unitNumber,
                BigDecimal confidence,
                boolean live,
                BigDecimal livenessScore,
                boolean spoofDetected,
                boolean maskDetected,
                String gateAction,
                String message) {
            this(verified, faceDetected, userId != null ? "USER:" + userId : null, userId, userName, userType,
                    unitNumber, confidence, live, livenessScore, spoofDetected, maskDetected, gateAction, message);
        }
    }
}
