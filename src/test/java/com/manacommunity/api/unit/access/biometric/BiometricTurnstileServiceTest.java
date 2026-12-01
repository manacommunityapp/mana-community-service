package com.manacommunity.api.unit.access.biometric;

import com.manacommunity.api.access.biometric.*;
import com.manacommunity.api.access.biometric.dto.BiometricDtos.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("BiometricTurnstileService Unit Tests")
public class BiometricTurnstileServiceTest {

    @Mock
    private BiometricTurnstileRepository turnstileRepository;

    @Mock
    private BiometricUserEnrollmentRepository enrollmentRepository;

    @Mock
    private BiometricAccessLogRepository accessLogRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private BiometricTurnstileServiceImpl service;

    @Test
    @DisplayName("Client supplied identity and scores never unlock the relay without a trusted verifier")
    void testVerifyFaceFailsClosedWithoutTrustedVerifier() {
        VerifyFaceRequest req = VerifyFaceRequest.builder()
                .turnstileIdentifier("TS-01")
                .faceEmbeddingHash("hash_sunita_123")
                .confidenceScore(new BigDecimal("0.97"))
                .build();

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.verifyFace(req));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        verifyNoInteractions(turnstileRepository, enrollmentRepository, accessLogRepository, messagingTemplate);
    }
}
