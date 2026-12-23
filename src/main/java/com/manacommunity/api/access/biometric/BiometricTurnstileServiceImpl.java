package com.manacommunity.api.access.biometric;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.access.biometric.BiometricEnums.*;
import com.manacommunity.api.access.biometric.TrustedBiometricVerifier.*;
import com.manacommunity.api.access.biometric.dto.BiometricDtos.*;
import com.manacommunity.api.access.biometric.engine.TurnstileAccessRuleEngine;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.hrm.dto.AttendanceResponse;
import com.manacommunity.api.hrm.dto.CheckInRequest;
import com.manacommunity.api.hrm.dto.CheckOutRequest;
import com.manacommunity.api.hrm.entity.HrContractorPunch;
import com.manacommunity.api.hrm.entity.HrContractorWorker;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.repository.HrContractorWorkerRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.service.ContractorWorkforceService;
import com.manacommunity.api.hrm.service.HrAttendanceService;
import com.manacommunity.api.hrm.service.TimeGuardEvaluatorService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class BiometricTurnstileServiceImpl implements BiometricTurnstileService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BiometricTurnstileRepository turnstileRepository;
    private final BiometricUserEnrollmentRepository enrollmentRepository;
    private final BiometricAccessLogRepository accessLogRepository;
    private final AppUserRepository userRepository;
    private final CommunityRepository communityRepository;
    private final TurnstileAccessRuleEngine ruleEngine;
    private final SimpMessagingTemplate messagingTemplate;
    private final TimeGuardEvaluatorService timeGuardEvaluatorService;

    @Autowired(required = false)
    private BiometricEdgeSyncService edgeSyncService;

    @Autowired(required = false)
    private com.manacommunity.platform.websocket.ClusterStompRedisPublisher stompRedisPublisher;

    @Autowired(required = false)
    private TrustedBiometricVerifier trustedVerifier;

    @Autowired(required = false)
    private KioskAttestationService kioskAttestationService;

    @Autowired(required = false)
    private HrEmployeeRepository employeeRepository;

    @Autowired(required = false)
    private HrAttendanceService hrAttendanceService;

    @Autowired(required = false)
    private HrContractorWorkerRepository contractorWorkerRepository;

    @Autowired(required = false)
    private ContractorWorkforceService contractorWorkforceService;

    @Autowired(required = false)
    private HrTurnstileOfflinePunchRepository offlinePunchRepository;

    @Override
    @Transactional
    public VerifyFaceResult verifyFace(VerifyFaceRequest request) {
        TrustedBiometricVerifier verifier = requireTrustedVerifier();
        if (request.getFaceImageBase64() == null || request.getFaceImageBase64().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A live face image is required; client-computed confidence scores are never trusted");
        }

        BiometricTurnstile turnstile = turnstileRepository.findByTurnstileIdentifier(request.getTurnstileIdentifier())
                .orElseThrow(() -> new ResourceNotFoundException("BiometricTurnstile", request.getTurnstileIdentifier()));

        if (kioskAttestationService != null) {
            String signedPayload = request.getTurnstileIdentifier() + "|"
                    + (request.getDeviceTimestamp() != null ? request.getDeviceTimestamp() : "") + "|"
                    + KioskAttestationService.sha256Hex(request.getFaceImageBase64());
            kioskAttestationService.verifyAttestedDevice(
                    request.getDeviceId(),
                    request.getTurnstileIdentifier(),
                    signedPayload,
                    request.getDeviceSignature());
        }

        turnstile.setLastHeartbeat(LocalDateTime.now());
        turnstileRepository.save(turnstile);

        MatchResult match = runVisionMatch(verifier, turnstile, request.getFaceImageBase64());
        return evaluateAndLogMatch(turnstile, match, request.getSnapshotUrl());
    }

    @Override
    @Transactional
    public void enrollUser(EnrollBiometricRequest request) {
        TrustedBiometricVerifier verifier = requireTrustedVerifier(
                "Biometric enrollment requires a trusted template extraction and device attestation service");
        if (request.getFaceImageBase64() == null || request.getFaceImageBase64().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A captured face image is required for server-side biometric template extraction");
        }

        ExtractResult extract = verifier.extractEmbedding(request.getFaceImageBase64());
        if (!extract.faceDetected() || !extract.live() || !extract.success() || extract.embedding().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    extract.message() != null && !extract.message().isBlank()
                            ? extract.message()
                            : "Unable to extract a live facial template from the supplied image");
        }

        Community community = communityRepository.findById(request.getCommunityId())
                .orElseThrow(() -> new ResourceNotFoundException("Community", request.getCommunityId()));
        AppUser user = userRepository.findById(request.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", request.getUserId()));

        String vectorJson;
        try {
            vectorJson = MAPPER.writeValueAsString(extract.embedding());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize biometric template", e);
        }

        BiometricUserEnrollment enrollment = enrollmentRepository.findByUserId(user.getId())
                .orElseGet(() -> BiometricUserEnrollment.builder()
                        .community(community)
                        .user(user)
                        .build());

        enrollment.setPersonType(request.getPersonType());
        enrollment.setPersonName(request.getPersonName());
        enrollment.setUnitNumber(request.getUnitNumber());
        enrollment.setFaceEmbeddingHash(extract.embeddingHash());
        enrollment.setEmbeddingVectorB64(vectorJson);
        enrollment.setFaceFeatureVersion(request.getFaceFeatureVersion() != null ? request.getFaceFeatureVersion() : "OpenCV-Grad256-v1");
        enrollment.setEnrollmentStatus(EnrollmentStatus.ENROLLED);
        if (request.getTimeWindowStart() != null) enrollment.setTimeWindowStart(request.getTimeWindowStart());
        if (request.getTimeWindowEnd() != null) enrollment.setTimeWindowEnd(request.getTimeWindowEnd());
        if (request.getAllowedDays() != null) enrollment.setAllowedDays(request.getAllowedDays());

        BiometricUserEnrollment saved = enrollmentRepository.save(enrollment);
        if (edgeSyncService != null) {
            edgeSyncService.publishEnrollmentDelta(saved, vectorJson);
        }
        log.info("Server-verified biometric template registered for user {} ({})", user.getId(), request.getPersonName());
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
        TrustedBiometricVerifier verifier = requireTrustedVerifier(
                "Kiosk attendance requires trusted biometric matching and device attestation");
        if (request.getFaceImageBase64() == null || request.getFaceImageBase64().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A live face capture is required for kiosk attendance");
        }

        BiometricTurnstile turnstile = turnstileRepository.findByTurnstileIdentifier(request.getTurnstileIdentifier())
                .orElseThrow(() -> new ResourceNotFoundException("BiometricTurnstile", request.getTurnstileIdentifier()));

        if (kioskAttestationService != null) {
            String tsRaw = request.getDeviceTimestampRaw() != null
                    ? request.getDeviceTimestampRaw()
                    : (request.getDeviceTimestamp() != null ? request.getDeviceTimestamp().toString() : "");
            String signedPayload = request.getTurnstileIdentifier() + "|"
                    + tsRaw + "|"
                    + KioskAttestationService.sha256Hex(request.getFaceImageBase64());
            kioskAttestationService.verifyAttestedDevice(
                    request.getDeviceId(),
                    request.getTurnstileIdentifier(),
                    signedPayload,
                    request.getDeviceSignature());
        }

        turnstile.setLastHeartbeat(LocalDateTime.now());
        turnstileRepository.save(turnstile);

        MatchResult match = runVisionMatch(verifier, turnstile, request.getFaceImageBase64());
        VerifyFaceResult verifyResult = evaluateAndLogMatch(turnstile, match, request.getSnapshotUrl());

        Long communityId = turnstile.getCommunity() != null ? turnstile.getCommunity().getId() : 1L;
        AttendanceBackfill outcome = recordVerifiedAttendance(
                communityId, match, verifyResult, request.getPunchType(),
                LocalDateTime.now(), request.getLatitude(), request.getLongitude(),
                request.getDeviceId(), request.getTurnstileIdentifier());

        if (timeGuardEvaluatorService != null) {
            timeGuardEvaluatorService.evaluateBiometricAttempt(
                    outcome.orgId(),
                    communityId,
                    match.userName(),
                    verifyResult.getPersonType(),
                    outcome.contractorAgencyName(),
                    request.getTurnstileIdentifier(),
                    match.confidence(),
                    match.livenessScore(),
                    match.live(),
                    match.spoofDetected(),
                    request.getLatitude(),
                    request.getLongitude()
            );
        }

        return KioskAttendanceResult.builder()
                .turnstileIdentifier(verifyResult.getTurnstileIdentifier())
                .decision(verifyResult.getDecision())
                .relayUnlock(verifyResult.isRelayUnlock())
                .relayUnlockDurationMs(verifyResult.getRelayUnlockDurationMs())
                .personName(verifyResult.getPersonName())
                .personType(verifyResult.getPersonType())
                .unitNumber(verifyResult.getUnitNumber())
                .confidenceScore(verifyResult.getConfidenceScore())
                .message(verifyResult.getMessage())
                .shiftName(outcome.shiftName())
                .workHoursToday(outcome.workHours())
                .punchType(request.getPunchType())
                .contractorAgencyName(outcome.contractorAgencyName())
                .autoAssignedShift(outcome.autoAssignedShift())
                .maskDetected(match.maskDetected())
                .live(match.live())
                .build();
    }

    @Override
    @Transactional
    public OfflinePunchSyncResponse syncOfflinePunches(OfflinePunchSyncRequest request) {
        TrustedBiometricVerifier verifier = requireTrustedVerifier(
                "Offline punch replay requires signed device records; device attestation is not configured");
        if (kioskAttestationService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Offline punch replay requires signed device records; device attestation is not configured");
        }
        if (request.getPunches() == null || request.getPunches().isEmpty()) {
            return OfflinePunchSyncResponse.builder().syncedCount(0).failedCount(0).message("No punches to sync").build();
        }

        int synced = 0;
        int failed = 0;
        for (OfflinePunchRecordDto punch : request.getPunches()) {
            try {
                if (offlinePunchRepository != null && offlinePunchRepository.existsById(punch.getId())) {
                    // Idempotent: already processed earlier
                    synced++;
                    continue;
                }
                if (punch.getFaceImageBase64() == null || punch.getFaceImageBase64().isBlank()) {
                    failed++;
                    continue;
                }
                String payload = punch.getTurnstileIdentifier() + "|" + punch.getId() + "|"
                        + (punch.getTimestamp() != null ? punch.getTimestamp().toString() : "") + "|"
                        + KioskAttestationService.sha256Hex(punch.getFaceImageBase64());
                kioskAttestationService.verifyAttestedDevice(
                        punch.getDeviceId(), punch.getTurnstileIdentifier(), payload, punch.getDeviceSignature());

                BiometricTurnstile turnstile = turnstileRepository.findByTurnstileIdentifier(punch.getTurnstileIdentifier())
                        .orElseThrow(() -> new ResourceNotFoundException("BiometricTurnstile", punch.getTurnstileIdentifier()));

                MatchResult match = runVisionMatch(verifier, turnstile, punch.getFaceImageBase64());
                VerifyFaceResult res = evaluateAndLogMatch(turnstile, match, punch.getSnapshotUrl());

                if (offlinePunchRepository != null) {
                    offlinePunchRepository.save(HrTurnstileOfflinePunch.builder()
                            .punchUuid(punch.getId())
                            .turnstileIdentifier(punch.getTurnstileIdentifier())
                            .faceEmbeddingHash(KioskAttestationService.sha256Hex(punch.getFaceImageBase64()))
                            .punchType(punch.getPunchType() != null ? punch.getPunchType() : "CLOCK_IN")
                            .confidenceScore(match.confidence() != null ? match.confidence() : BigDecimal.ZERO)
                            .deviceTimestamp(punch.getTimestamp() != null ? punch.getTimestamp() : LocalDateTime.now())
                            .syncedAt(LocalDateTime.now())
                            .decision(res.getDecision().name())
                            .deviceId(punch.getDeviceId())
                            .deviceSignature(punch.getDeviceSignature())
                            .latitude(punch.getLatitude())
                            .longitude(punch.getLongitude())
                            .build());
                }

                if (res.isRelayUnlock()) {
                    Long communityId = turnstile.getCommunity() != null ? turnstile.getCommunity().getId() : 1L;
                    recordVerifiedAttendance(
                            communityId, match, res, punch.getPunchType(),
                            punch.getTimestamp() != null ? punch.getTimestamp() : LocalDateTime.now(),
                            punch.getLatitude(), punch.getLongitude(),
                            punch.getDeviceId(), punch.getTurnstileIdentifier());
                    synced++;
                } else {
                    failed++;
                }
            } catch (Exception e) {
                log.warn("Rejected offline punch {}: {}", punch.getId(), e.getMessage());
                failed++;
            }
        }

        return OfflinePunchSyncResponse.builder()
                .syncedCount(synced)
                .failedCount(failed)
                .message(String.format("Synced %d attested offline punches; %d rejected", synced, failed))
                .build();
    }

    private record AttendanceBackfill(
            Long orgId,
            String shiftName,
            String workHours,
            String contractorAgencyName,
            boolean autoAssignedShift
    ) {}

    private AttendanceBackfill recordVerifiedAttendance(
            Long communityId,
            MatchResult match,
            VerifyFaceResult verifyResult,
            String punchType,
            LocalDateTime when,
            Double latitude,
            Double longitude,
            String deviceId,
            String turnstileIdentifier) {
        Long orgId = 1L;
        String workHours = null;
        String shiftName = null;
        String agencyName = null;
        boolean autoAssignedShift = false;

        if (!verifyResult.isRelayUnlock()) {
            return new AttendanceBackfill(orgId, null, null, null, false);
        }

        if (match.candidateId() != null && match.candidateId().startsWith("CONTRACTOR:") && contractorWorkforceService != null) {
            try {
                Long workerId = Long.parseLong(match.candidateId().substring("CONTRACTOR:".length()));
                HrContractorPunch.Direction dir = "CLOCK_OUT".equalsIgnoreCase(punchType)
                        ? HrContractorPunch.Direction.OUT
                        : HrContractorPunch.Direction.IN;
                var workerOpt = contractorWorkforceService.recordBiometricPunch(
                        communityId, workerId, dir, when, turnstileIdentifier);
                if (workerOpt.isPresent()) {
                    HrContractorWorker w = workerOpt.get();
                    orgId = w.getOrganizationId();
                    shiftName = w.getShiftName();
                    if (w.getAgency() != null) agencyName = w.getAgency().getAgencyName();
                }
            } catch (Exception ex) {
                log.debug("Contractor biometric punch handling skipped: {}", ex.getMessage());
            }
        } else if (match.userId() != null && employeeRepository != null && hrAttendanceService != null) {
            List<HrEmployee> emps = employeeRepository.findByManaUserId(match.userId());
            if (!emps.isEmpty()) {
                HrEmployee emp = emps.get(0);
                orgId = emp.getOrganization() != null ? emp.getOrganization().getId() : 1L;
                try {
                    if ("CLOCK_OUT".equalsIgnoreCase(punchType)) {
                        CheckOutRequest outReq = new CheckOutRequest();
                        outReq.setSource("KIOSK_FACE");
                        outReq.setLatitude(latitude);
                        outReq.setLongitude(longitude);
                        outReq.setDeviceId(deviceId != null ? deviceId : turnstileIdentifier);
                        AttendanceResponse resp = hrAttendanceService.checkOut(emp, outReq);
                        if (resp.getTotalWorkMinutes() != null) {
                            workHours = (resp.getTotalWorkMinutes() / 60) + "h " + (resp.getTotalWorkMinutes() % 60) + "m";
                        }
                    } else if ("CLOCK_IN".equalsIgnoreCase(punchType)) {
                        CheckInRequest inReq = new CheckInRequest();
                        inReq.setSource("KIOSK_FACE");
                        inReq.setLatitude(latitude);
                        inReq.setLongitude(longitude);
                        inReq.setDeviceId(deviceId != null ? deviceId : turnstileIdentifier);
                        hrAttendanceService.checkIn(emp, inReq);
                        autoAssignedShift = true;
                    }
                } catch (IllegalStateException ex) {
                    log.debug("Kiosk attendance state note for user {}: {}", match.userId(), ex.getMessage());
                }
            }
        }
        return new AttendanceBackfill(orgId, shiftName, workHours, agencyName, autoAssignedShift);
    }

    private TrustedBiometricVerifier requireTrustedVerifier() {
        return requireTrustedVerifier("Trusted biometric matching and device attestation are not configured");
    }

    private TrustedBiometricVerifier requireTrustedVerifier(String msg) {
        if (trustedVerifier == null || !trustedVerifier.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg);
        }
        return trustedVerifier;
    }

    private MatchResult runVisionMatch(TrustedBiometricVerifier verifier, BiometricTurnstile turnstile, String imageB64) {
        Long communityId = turnstile.getCommunity().getId();
        List<BiometricUserEnrollment> enrollments =
                enrollmentRepository.findByCommunityIdAndEnrollmentStatus(communityId, EnrollmentStatus.ENROLLED);
        List<EnrolledCandidate> candidates = new ArrayList<>();
        for (BiometricUserEnrollment e : enrollments) {
            List<Double> vec = parseEmbedding(e.getEmbeddingVectorB64());
            if (!vec.isEmpty()) {
                candidates.add(new EnrolledCandidate(
                        "USER:" + e.getUser().getId(),
                        e.getUser().getId(),
                        e.getPersonName(),
                        e.getPersonType() != null ? e.getPersonType().name() : "RESIDENT",
                        e.getUnitNumber(),
                        vec
                ));
            }
        }
        if (contractorWorkerRepository != null) {
            for (HrContractorWorker w : contractorWorkerRepository.findBiometricEnrolledByCommunityId(communityId)) {
                // Off the rolls (worker or whole agency): their face no longer opens the gate.
                if ("INACTIVE".equalsIgnoreCase(w.getStatus())
                        || (w.getAgency() != null && Boolean.FALSE.equals(w.getAgency().getIsActive()))) {
                    continue;
                }
                List<Double> vec = parseEmbedding(w.getEmbeddingVectorB64());
                if (!vec.isEmpty()) {
                    candidates.add(new EnrolledCandidate(
                            "CONTRACTOR:" + w.getId(),
                            w.getId(),
                            w.getFullName(),
                            BiometricPersonType.VENDOR_WORKER.name(),
                            w.getAgency() != null ? w.getAgency().getAgencyName() : null,
                            vec
                    ));
                }
            }
        }
        return verifier.matchFace(imageB64, turnstile.getTurnstileIdentifier(), candidates);
    }

    private VerifyFaceResult evaluateAndLogMatch(BiometricTurnstile turnstile, MatchResult match, String snapshotUrl) {
        Optional<BiometricUserEnrollment> enrollmentOpt = Optional.empty();
        if (match.candidateId() != null && match.candidateId().startsWith("CONTRACTOR:") && contractorWorkerRepository != null) {
            try {
                Long workerId = Long.parseLong(match.candidateId().substring("CONTRACTOR:".length()));
                enrollmentOpt = contractorWorkerRepository.findById(workerId)
                        .map(w -> BiometricUserEnrollment.builder()
                                .community(turnstile.getCommunity())
                                .personName(w.getFullName())
                                .personType(BiometricPersonType.VENDOR_WORKER)
                                .unitNumber(w.getAgency() != null ? w.getAgency().getAgencyName() : null)
                                .enrollmentStatus("ACTIVE".equalsIgnoreCase(w.getStatus()) && Boolean.TRUE.equals(w.getDpdpConsentSigned())
                                        ? EnrollmentStatus.ENROLLED
                                        : EnrollmentStatus.REVOKED)
                                .timeWindowStart("00:00")
                                .timeWindowEnd("23:59")
                                .allowedDays("MON,TUE,WED,THU,FRI,SAT,SUN")
                                .build());
            } catch (NumberFormatException ignored) {
                // Fall back to empty
            }
        } else if (match.userId() != null && turnstile.getCommunity() != null) {
            enrollmentOpt = enrollmentRepository.findByCommunityIdAndUserId(turnstile.getCommunity().getId(), match.userId());
        }

        LocalDateTime now = LocalDateTime.now();
        var eval = ruleEngine.evaluate(
                turnstile,
                enrollmentOpt,
                match.confidence(),
                match.livenessScore(),
                now
        );

        String personName = enrollmentOpt.map(BiometricUserEnrollment::getPersonName)
                .orElse(match.userName() != null ? match.userName() : "Unknown Person");
        BiometricPersonType personType = enrollmentOpt.map(BiometricUserEnrollment::getPersonType)
                .orElse(BiometricPersonType.VENDOR_WORKER);
        String unitNumber = enrollmentOpt.map(BiometricUserEnrollment::getUnitNumber).orElse(null);
        Long userId = enrollmentOpt.map(e -> e.getUser() != null ? e.getUser().getId() : null).orElse(null);

        BiometricAccessLog accessLog = BiometricAccessLog.builder()
                .turnstile(turnstile)
                .community(turnstile.getCommunity())
                .userId(userId)
                .personType(personType)
                .personName(personName)
                .unitNumber(unitNumber)
                .confidenceScore(match.confidence() != null ? match.confidence() : BigDecimal.ZERO)
                .accessDecision(eval.decision())
                .failureReason(eval.reason())
                .snapshotUrl(snapshotUrl)
                .timestamp(now)
                .build();
        accessLogRepository.save(accessLog);

        String turnstileDest = "/topic/community/" + turnstile.getCommunity().getId() + "/turnstile";
        Map<String, Object> turnstilePayload = Map.of(
                "turnstile", turnstile.getTurnstileIdentifier(),
                "decision", eval.decision().name(),
                "personName", personName,
                "personType", personType.name(),
                "confidence", match.confidence() != null ? match.confidence() : BigDecimal.ZERO,
                "relayUnlock", eval.unlockRelay(),
                "timestamp", now.toString()
        );
        if (stompRedisPublisher != null) {
            stompRedisPublisher.publishTopic(turnstileDest, turnstilePayload);
        } else {
            messagingTemplate.convertAndSend(turnstileDest, (Object) turnstilePayload);
        }

        if (eval.unlockRelay()) {
            String relayDest = "/topic/access/turnstiles/" + turnstile.getTurnstileIdentifier() + "/relay";
            Map<String, Object> relayPayload = Map.of(
                    "turnstileIdentifier", turnstile.getTurnstileIdentifier(),
                    "action", "PULSE_UNLOCK",
                    "durationMs", turnstile.getRelayUnlockMs() != null ? turnstile.getRelayUnlockMs() : 3000,
                    "personName", personName,
                    "timestamp", now.toString()
            );
            if (stompRedisPublisher != null) {
                stompRedisPublisher.publishTopic(relayDest, relayPayload);
            } else {
                messagingTemplate.convertAndSend(relayDest, (Object) relayPayload);
            }
        }

        return VerifyFaceResult.builder()
                .turnstileIdentifier(turnstile.getTurnstileIdentifier())
                .decision(eval.decision())
                .relayUnlock(eval.unlockRelay())
                .relayUnlockDurationMs(turnstile.getRelayUnlockMs() != null ? turnstile.getRelayUnlockMs() : 3000)
                .personName(personName)
                .personType(personType)
                .unitNumber(unitNumber)
                .confidenceScore(match.confidence())
                .message(eval.reason())
                .build();
    }

    private static List<Double> parseEmbedding(String vectorJson) {
        if (vectorJson == null || vectorJson.isBlank()) return List.of();
        try {
            return MAPPER.readValue(vectorJson, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
