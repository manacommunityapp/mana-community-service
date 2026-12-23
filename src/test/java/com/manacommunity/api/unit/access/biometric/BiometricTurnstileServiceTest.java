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

    @Test
    @DisplayName("Configured vision verifier rejects requests missing live image")
    void testVerifyFaceRejectsMissingImageEvenWhenConfigured() throws Exception {
        TrustedBiometricVerifier verifier = mock(TrustedBiometricVerifier.class);
        when(verifier.isConfigured()).thenReturn(true);
        injectField(service, "trustedVerifier", verifier);

        VerifyFaceRequest req = VerifyFaceRequest.builder()
                .turnstileIdentifier("TS-01")
                .faceEmbeddingHash("client_only_spoof")
                .confidenceScore(new BigDecimal("0.99"))
                .build();

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.verifyFace(req));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    @DisplayName("Configured vision verifier evaluates real match and liveness via TurnstileAccessRuleEngine")
    void testVerifyFaceWithTrustedVisionGrantsAndBroadcastsRelay() throws Exception {
        TrustedBiometricVerifier verifier = mock(TrustedBiometricVerifier.class);
        when(verifier.isConfigured()).thenReturn(true);
        injectField(service, "trustedVerifier", verifier);
        injectField(service, "ruleEngine", new com.manacommunity.api.access.biometric.engine.TurnstileAccessRuleEngine());

        com.manacommunity.api.model.Community comm = com.manacommunity.api.model.Community.builder().id(1L).build();
        BiometricTurnstile turnstile = BiometricTurnstile.builder()
                .id(10L)
                .turnstileIdentifier("TS-01")
                .turnstileName("Main Gate")
                .community(comm)
                .relayUnlockMs(3000)
                .status(BiometricEnums.TurnstileStatus.ONLINE)
                .build();
        when(turnstileRepository.findByTurnstileIdentifier("TS-01")).thenReturn(java.util.Optional.of(turnstile));

        com.manacommunity.api.user.model.AppUser user = new com.manacommunity.api.user.model.AppUser();
        user.setId(501L);
        BiometricUserEnrollment enrollment = BiometricUserEnrollment.builder()
                .id(1L)
                .community(comm)
                .user(user)
                .personName("Sunita Devi")
                .personType(BiometricEnums.BiometricPersonType.RESIDENT)
                .embeddingVectorB64("[0.5, 0.5]")
                .enrollmentStatus(BiometricEnums.EnrollmentStatus.ENROLLED)
                .build();
        when(enrollmentRepository.findByCommunityIdAndEnrollmentStatus(1L, BiometricEnums.EnrollmentStatus.ENROLLED))
                .thenReturn(java.util.List.of(enrollment));
        when(enrollmentRepository.findByCommunityIdAndUserId(1L, 501L))
                .thenReturn(java.util.Optional.of(enrollment));

        when(verifier.matchFace(eq("base64_img"), eq("TS-01"), anyList())).thenReturn(
                new TrustedBiometricVerifier.MatchResult(
                        true, true, 501L, "Sunita Devi", "RESIDENT", "A-101",
                        new BigDecimal("0.94"), true, new BigDecimal("0.91"),
                        false, false, "UNLOCK", "Verified"
                )
        );

        VerifyFaceRequest req = VerifyFaceRequest.builder()
                .turnstileIdentifier("TS-01")
                .faceImageBase64("base64_img")
                .build();
        VerifyFaceResult res = service.verifyFace(req);

        assertEquals(BiometricEnums.AccessDecision.GRANTED_OPEN, res.getDecision());
        assertTrue(res.isRelayUnlock());
        assertEquals("Sunita Devi", res.getPersonName());
        verify(accessLogRepository).save(any());
        verify(messagingTemplate).convertAndSend(eq("/topic/access/turnstiles/TS-01/relay"), any(Object.class));
    }

    @Test
    @DisplayName("Contractor worker face match records contractor punch and enforces DPDP consent")
    void testKioskAttendanceMatchesEnrolledContractorWorker() throws Exception {
        TrustedBiometricVerifier verifier = mock(TrustedBiometricVerifier.class);
        when(verifier.isConfigured()).thenReturn(true);
        injectField(service, "trustedVerifier", verifier);
        injectField(service, "ruleEngine", new com.manacommunity.api.access.biometric.engine.TurnstileAccessRuleEngine());

        var contractorRepo = mock(com.manacommunity.api.hrm.repository.HrContractorWorkerRepository.class);
        var contractorService = mock(com.manacommunity.api.hrm.service.ContractorWorkforceService.class);
        injectField(service, "contractorWorkerRepository", contractorRepo);
        injectField(service, "contractorWorkforceService", contractorService);

        com.manacommunity.api.model.Community comm = com.manacommunity.api.model.Community.builder().id(1L).build();
        BiometricTurnstile turnstile = BiometricTurnstile.builder()
                .id(10L).turnstileIdentifier("TS-STAFF-1").turnstileName("Staff Gate").community(comm)
                .relayUnlockMs(3000).status(BiometricEnums.TurnstileStatus.ONLINE).build();
        when(turnstileRepository.findByTurnstileIdentifier("TS-STAFF-1")).thenReturn(java.util.Optional.of(turnstile));

        var agency = com.manacommunity.api.hrm.entity.HrContractorAgency.builder()
                .id(5L).organizationId(9L).communityId(1L).agencyName("Apex Housekeeping").build();
        var worker = com.manacommunity.api.hrm.entity.HrContractorWorker.builder()
                .id(42L).agency(agency).organizationId(9L).workerCode("WRK-42").fullName("Ramesh Kumar")
                .shiftName("Morning").dpdpConsentSigned(true).status("ACTIVE").embeddingVectorB64("[0.5,0.5]").build();
        when(enrollmentRepository.findByCommunityIdAndEnrollmentStatus(1L, BiometricEnums.EnrollmentStatus.ENROLLED))
                .thenReturn(java.util.List.of());
        when(contractorRepo.findBiometricEnrolledByCommunityId(1L)).thenReturn(java.util.List.of(worker));
        when(contractorRepo.findById(42L)).thenReturn(java.util.Optional.of(worker));
        when(contractorService.recordBiometricPunch(eq(1L), eq(42L), any(), any(), eq("TS-STAFF-1")))
                .thenReturn(java.util.Optional.of(worker));

        when(verifier.matchFace(eq("base64_worker"), eq("TS-STAFF-1"), anyList())).thenReturn(
                new TrustedBiometricVerifier.MatchResult(
                        true, true, "CONTRACTOR:42", 42L, "Ramesh Kumar", "VENDOR_WORKER", "Apex Housekeeping",
                        new BigDecimal("0.93"), true, new BigDecimal("0.90"),
                        false, false, "UNLOCK", "Verified"
                )
        );

        KioskAttendanceRequest req = KioskAttendanceRequest.builder()
                .turnstileIdentifier("TS-STAFF-1")
                .faceImageBase64("base64_worker")
                .punchType("CLOCK_IN")
                .build();
        KioskAttendanceResult res = service.recordKioskAttendance(req);

        assertEquals(BiometricEnums.AccessDecision.GRANTED_OPEN, res.getDecision());
        assertEquals("Apex Housekeeping", res.getContractorAgencyName());
        assertEquals("Morning", res.getShiftName());
        verify(contractorService).recordBiometricPunch(eq(1L), eq(42L),
                eq(com.manacommunity.api.hrm.entity.HrContractorPunch.Direction.IN), any(), eq("TS-STAFF-1"));
    }

    @Test
    @DisplayName("A contractor taken off the rolls is not a face candidate, so the gate does not open for them")
    @SuppressWarnings("unchecked")
    void testInactiveContractorIsNotAFaceCandidate() throws Exception {
        TrustedBiometricVerifier verifier = mock(TrustedBiometricVerifier.class);
        when(verifier.isConfigured()).thenReturn(true);
        injectField(service, "trustedVerifier", verifier);
        injectField(service, "ruleEngine", new com.manacommunity.api.access.biometric.engine.TurnstileAccessRuleEngine());
        var contractorRepo = mock(com.manacommunity.api.hrm.repository.HrContractorWorkerRepository.class);
        injectField(service, "contractorWorkerRepository", contractorRepo);

        com.manacommunity.api.model.Community comm = com.manacommunity.api.model.Community.builder().id(1L).build();
        BiometricTurnstile turnstile = BiometricTurnstile.builder()
                .id(10L).turnstileIdentifier("TS-STAFF-1").turnstileName("Staff Gate").community(comm)
                .relayUnlockMs(3000).status(BiometricEnums.TurnstileStatus.ONLINE).build();
        when(turnstileRepository.findByTurnstileIdentifier("TS-STAFF-1")).thenReturn(java.util.Optional.of(turnstile));

        var agency = com.manacommunity.api.hrm.entity.HrContractorAgency.builder()
                .id(5L).organizationId(9L).communityId(1L).agencyName("Apex Housekeeping").build();
        var leaver = com.manacommunity.api.hrm.entity.HrContractorWorker.builder()
                .id(42L).agency(agency).organizationId(9L).workerCode("WRK-42").fullName("Ramesh Kumar")
                .dpdpConsentSigned(true).status("INACTIVE").embeddingVectorB64("[0.5,0.5]").build();
        var endedAgency = com.manacommunity.api.hrm.entity.HrContractorAgency.builder()
                .id(6L).organizationId(9L).communityId(1L).agencyName("Old Co").isActive(false).build();
        var endedWorker = com.manacommunity.api.hrm.entity.HrContractorWorker.builder()
                .id(43L).agency(endedAgency).organizationId(9L).workerCode("WRK-43").fullName("Sunil")
                .dpdpConsentSigned(true).status("ACTIVE").embeddingVectorB64("[0.4,0.6]").build();
        when(enrollmentRepository.findByCommunityIdAndEnrollmentStatus(1L, BiometricEnums.EnrollmentStatus.ENROLLED))
                .thenReturn(java.util.List.of());
        when(contractorRepo.findBiometricEnrolledByCommunityId(1L)).thenReturn(java.util.List.of(leaver, endedWorker));
        when(verifier.matchFace(eq("base64_worker"), eq("TS-STAFF-1"), anyList())).thenReturn(
                new TrustedBiometricVerifier.MatchResult(
                        false, true, null, null, null, "UNKNOWN", null,
                        BigDecimal.ZERO, true, new BigDecimal("0.90"), false, false, "DENY", "Face not recognised."));

        KioskAttendanceResult res = service.recordKioskAttendance(KioskAttendanceRequest.builder()
                .turnstileIdentifier("TS-STAFF-1").faceImageBase64("base64_worker").punchType("CLOCK_IN").build());

        org.mockito.ArgumentCaptor<java.util.List<TrustedBiometricVerifier.EnrolledCandidate>> sent =
                org.mockito.ArgumentCaptor.forClass(java.util.List.class);
        verify(verifier).matchFace(eq("base64_worker"), eq("TS-STAFF-1"), sent.capture());
        assertTrue(sent.getValue().isEmpty(), "inactive workers and ended agencies must not be matched");
        assertNotEquals(BiometricEnums.AccessDecision.GRANTED_OPEN, res.getDecision());
    }

    @Test
    @DisplayName("Offline punch replay skips duplicate punch UUIDs idempotently")
    void testOfflinePunchReplayIdempotent() throws Exception {
        TrustedBiometricVerifier verifier = mock(TrustedBiometricVerifier.class);
        when(verifier.isConfigured()).thenReturn(true);
        injectField(service, "trustedVerifier", verifier);

        var attestationSvc = mock(KioskAttestationService.class);
        var offlineRepo = mock(HrTurnstileOfflinePunchRepository.class);
        injectField(service, "kioskAttestationService", attestationSvc);
        injectField(service, "offlinePunchRepository", offlineRepo);

        when(offlineRepo.existsById("punch-uuid-1")).thenReturn(true);

        OfflinePunchSyncRequest req = OfflinePunchSyncRequest.builder()
                .punches(java.util.List.of(OfflinePunchRecordDto.builder()
                        .id("punch-uuid-1").turnstileIdentifier("TS-01").faceImageBase64("img").build()))
                .build();

        OfflinePunchSyncResponse resp = service.syncOfflinePunches(req);
        assertEquals(1, resp.getSyncedCount());
        assertEquals(0, resp.getFailedCount());
        verify(verifier, never()).matchFace(any(), any(), anyList());
    }

    private static void injectField(Object target, String name, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
