package com.manacommunity.api.access.biometric;

import com.manacommunity.api.access.biometric.BiometricEnums.*;
import com.manacommunity.api.access.biometric.dto.BiometricDtos.*;
import com.manacommunity.api.access.biometric.engine.TurnstileAccessRuleEngine;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class BiometricTurnstileServiceImpl implements BiometricTurnstileService {

    private final BiometricTurnstileRepository turnstileRepository;
    private final BiometricUserEnrollmentRepository enrollmentRepository;
    private final BiometricAccessLogRepository accessLogRepository;
    private final AppUserRepository userRepository;
    private final CommunityRepository communityRepository;
    private final TurnstileAccessRuleEngine ruleEngine;
    private final SimpMessagingTemplate messagingTemplate;
    private final com.manacommunity.api.hrm.service.TimeGuardEvaluatorService timeGuardEvaluatorService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private BiometricEdgeSyncService edgeSyncService;

    @Override
    @Transactional
    public VerifyFaceResult verifyFace(VerifyFaceRequest request) {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Trusted biometric matching and device attestation are not configured");
    }

    @Override
    @Transactional
    public void enrollUser(EnrollBiometricRequest request) {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Biometric enrollment requires a trusted template extraction and device attestation service");
    }

    @Override
    @Transactional(readOnly = true)
    public List<BiometricTurnstileDto> getTurnstilesForCommunity(Long communityId) {
        return turnstileRepository.findByCommunityId(communityId).stream()
                .map(t -> BiometricTurnstileDto.builder()
                        .id(t.getId())
                        .turnstileIdentifier(t.getTurnstileIdentifier())
                        .turnstileName(t.getTurnstileName())
                        .communityId(t.getCommunity().getId())
                        .gateLocation(t.getGateLocation())
                        .direction(t.getDirection())
                        .status(t.getStatus())
                        .relayUnlockMs(t.getRelayUnlockMs())
                        .lastHeartbeat(t.getLastHeartbeat())
                        .build())
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<BiometricAccessLogDto> getAccessLogs(Long communityId, Pageable pageable) {
        return accessLogRepository.findByCommunityIdOrderByTimestampDesc(communityId, pageable)
                .map(l -> BiometricAccessLogDto.builder()
                        .id(l.getId())
                        .turnstileId(l.getTurnstile().getId())
                        .turnstileName(l.getTurnstile().getTurnstileName())
                        .personName(l.getPersonName())
                        .personType(l.getPersonType())
                        .unitNumber(l.getUnitNumber())
                        .confidenceScore(l.getConfidenceScore())
                        .accessDecision(l.getAccessDecision())
                        .failureReason(l.getFailureReason())
                        .snapshotUrl(l.getSnapshotUrl())
                        .timestamp(l.getTimestamp())
                        .build());
    }

    @Override
    @Transactional
    public void setTurnstileStatus(Long communityId, Long turnstileId, TurnstileStatus status) {
        BiometricTurnstile turnstile = turnstileRepository.findById(turnstileId)
                .orElseThrow(() -> new ResourceNotFoundException("BiometricTurnstile", turnstileId));
        if (turnstile.getCommunity() == null || !turnstile.getCommunity().getId().equals(communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community access denied");
        }
        turnstile.setStatus(status);
        turnstileRepository.save(turnstile);
    }

    @Override
    @Transactional
    public KioskAttendanceResult recordKioskAttendance(KioskAttendanceRequest request) {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Kiosk attendance requires trusted biometric matching and device attestation");
    }

    @Override
    @Transactional
    public OfflinePunchSyncResponse syncOfflinePunches(OfflinePunchSyncRequest request) {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Offline punch replay requires signed device records; device attestation is not configured");
    }
}
