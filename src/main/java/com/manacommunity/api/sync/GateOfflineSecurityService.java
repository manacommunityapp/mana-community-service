package com.manacommunity.api.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.communityops.pass.DigitalPass;
import com.manacommunity.api.communityops.pass.DigitalPassRepository;
import com.manacommunity.api.communityops.pass.PassStatus;
import com.manacommunity.api.communityops.pass.PassType;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.schoolbus.entity.BusTripLog;
import com.manacommunity.api.schoolbus.entity.RegisteredChild;
import com.manacommunity.api.schoolbus.repository.BusTripLogRepository;
import com.manacommunity.api.schoolbus.repository.RegisteredChildRepository;
import com.manacommunity.api.sync.SyncEnums.SyncEntityType;
import com.manacommunity.api.sync.SyncEnums.SyncStatus;
import com.manacommunity.api.sync.dto.SyncDtos.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.visitor.entity.VisitorAuditLog;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorAuditLogRepository;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Handles offline gate tablet enrollment, signed pre-authorized morning-rush roster generation,
 * HMAC payload/signature verification, pass-nonce anti-replay checks, and domain reconciliation
 * (VisitorPass, DigitalPass, SchoolBus BusTripLog) with append-only GateEntryAudit records.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GateOfflineSecurityService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final GateOfflineDeviceRepository deviceRepository;
    private final GateEntryAuditRepository auditRepository;
    private final CommunityRepository communityRepository;
    private final VisitorPassRepository visitorPassRepository;
    private final VisitorAuditLogRepository visitorAuditLogRepository;
    private final DigitalPassRepository digitalPassRepository;
    private final RegisteredChildRepository registeredChildRepository;
    private final BusTripLogRepository busTripLogRepository;
    private final ObjectMapper objectMapper;

    // The new tablet is kept, waiting for approval, even though registering it then refuses.
    @Transactional(noRollbackFor = GateTabletPendingException.class)
    public SignedGateRosterBundle registerDeviceAndBuildRoster(
            Long communityId, String deviceId, String gateName) {
        Community community = communityRepository.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community", communityId));

        GateOfflineDevice device = deviceRepository.findByCommunityIdAndDeviceId(communityId, deviceId)
                .orElseGet(() -> GateOfflineDevice.builder()
                        .community(community)
                        .deviceId(deviceId)
                        .gateName(gateName)
                        .signingSecret(newSigningSecret())
                        // A guard login alone must not be enough to get a key and the pass list.
                        .status(GateOfflineDevice.PENDING)
                        .build());
        if (device.isPending()) {
            if (!device.isGateAssigned()) device.setGateName(gateName);
            Long waitingGuard = signedInUserId();
            if (waitingGuard != null) device.setLastUserId(waitingGuard);
            device.setLastSeenAt(LocalDateTime.now());
            deviceRepository.save(device);
        }
        device.requireActive();

        // Once an admin has assigned a gate, the tablet can no longer rename it.
        if (!device.isGateAssigned()) device.setGateName(gateName);
        device.setLastSeenAt(LocalDateTime.now());
        Long guardId = signedInUserId();
        if (guardId != null) device.setLastUserId(guardId);
        device.setRosterVersion(device.getRosterVersion() + 1);
        device = deviceRepository.save(device);

        return buildSignedRosterBundle(communityId, device);
    }

    /** The signed-in user, if any; null for calls without one (tests, jobs). */
    private static Long signedInUserId() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof com.manacommunity.api.user.security.UserPrincipal p ? p.getId() : null;
    }

    @Transactional(readOnly = true)
    public SignedGateRosterBundle getSignedRoster(Long communityId, String deviceId) {
        GateOfflineDevice device = deviceRepository.findByCommunityIdAndDeviceId(communityId, deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("GateOfflineDevice", deviceId));
        device.requireActive();
        return buildSignedRosterBundle(communityId, device);
    }

    static String newSigningSecret() {
        byte[] secret = new byte[32];
        SECURE_RANDOM.nextBytes(secret);
        return HexFormat.of().formatHex(secret);
    }

    /** Pass times are stored without a zone, so the tablet is told which one they are in. */
    private static String withZone(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toOffsetDateTime().toString();
    }

    private SignedGateRosterBundle buildSignedRosterBundle(Long communityId, GateOfflineDevice device) {
        Instant now = Instant.now();
        List<SignedPreAuthEntryDto> entries = new ArrayList<>();
        List<String> revokedCodes = new ArrayList<>();
        List<OfflineOtpDto> otpCodes = new ArrayList<>();

        // 1. Pre-authorized / currently inside visitors
        List<VisitorPass> passes = visitorPassRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
        for (VisitorPass vp : passes) {
            if (vp.getStatus() == VisitorPass.PassStatus.APPROVED || vp.getStatus() == VisitorPass.PassStatus.CHECKED_IN) {
                entries.add(SignedPreAuthEntryDto.builder()
                        .entityType(SyncEntityType.VISITOR_PASS)
                        .entityId(vp.getId())
                        .passCode(vp.getPassCode())
                        .subjectName(vp.getVisitorName())
                        .flatOrStop(vp.getFlatNumber())
                        .vehicleOrBusRef(vp.getVehicleNumber())
                        .status(vp.getStatus().name())
                        .validFrom(withZone(vp.getCreatedAt()))
                        .validUntil(vp.getExpectedAt() != null ? withZone(vp.getExpectedAt().plusHours(12)) : null)
                        .singleUse(true)
                        .build());
                // An approved visitor's OTP, so the tablet can check it offline.
                if (vp.getStatus() == VisitorPass.PassStatus.APPROVED && vp.getOtpHash() != null
                        && (vp.getOtpExpiresAt() == null || vp.getOtpExpiresAt().isAfter(LocalDateTime.now()))) {
                    otpCodes.add(OfflineOtpDto.builder().entityId(vp.getId()).otpHash(vp.getOtpHash()).build());
                }
            } else if (vp.getStatus() == VisitorPass.PassStatus.REJECTED || vp.getStatus() == VisitorPass.PassStatus.CANCELLED
                    || vp.getStatus() == VisitorPass.PassStatus.DENIED) {
                if (vp.getPassCode() != null) revokedCodes.add(vp.getPassCode());
            }
        }

        // 2. Active Digital Passes
        for (DigitalPass dp : digitalPassRepository.findByCommunityIdAndStatusAndValidUntilAfter(
                communityId, PassStatus.ACTIVE, now)) {
            entries.add(SignedPreAuthEntryDto.builder()
                    .entityType(SyncEntityType.DIGITAL_PASS)
                    .entityId(dp.getId())
                    .passCode(dp.getToken())
                    .subjectName(dp.getVisitorName())
                    .flatOrStop(dp.getFlatNumber())
                    .vehicleOrBusRef(dp.getVehicleNumber())
                    .status(dp.getStatus().name())
                    .validFrom(dp.getValidFrom() != null ? dp.getValidFrom().toString() : null)
                    .validUntil(dp.getValidUntil() != null ? dp.getValidUntil().toString() : null)
                    .singleUse(dp.getPassType() == PassType.DELIVERY || dp.getPassType() == PassType.GUEST)
                    .build());
        }

        // 3. Pre-authorized Morning School-Bus Children
        for (RegisteredChild child : registeredChildRepository.findByCommunityIdAndStatus(communityId, "ACTIVE")) {
            entries.add(SignedPreAuthEntryDto.builder()
                    .entityType(SyncEntityType.SCHOOL_BUS_ENTRY)
                    .entityId(child.getId())
                    .passCode("SB-" + child.getId() + "-" + (child.getBusId() != null ? child.getBusId() : "0"))
                    .subjectName(child.getName())
                    .flatOrStop(child.getStopName())
                    .vehicleOrBusRef(child.getBusId() != null ? "BUS-" + child.getBusId() : child.getSchoolName())
                    .status(child.getStatus())
                    .validFrom(withZone(LocalDate.now().atStartOfDay()))
                    .validUntil(withZone(LocalDate.now().plusDays(1).atStartOfDay()))
                    .singleUse(false)
                    .build());
        }

        long serverEpochMs = now.toEpochMilli();
        long expiresAtEpochMs = serverEpochMs + 4 * 60 * 60 * 1000L; // 4-hour morning/evening rush window
        String canonical = buildRosterCanonicalV2(
                communityId, device.getDeviceId(), device.getRosterVersion(), serverEpochMs, entries, revokedCodes);
        String sig = hmacSha256(device.getSigningSecret(), canonical);
        String otpSig = hmacSha256(device.getSigningSecret(),
                buildOtpCanonical(communityId, device.getDeviceId(), device.getRosterVersion(), serverEpochMs, otpCodes));

        return SignedGateRosterBundle.builder()
                .communityId(communityId)
                .deviceId(device.getDeviceId())
                .gateName(device.getGateName())
                .gateAssigned(device.isGateAssigned())
                .signingSecret(device.getSigningSecret())
                .rosterVersion(device.getRosterVersion())
                .serverEpochMs(serverEpochMs)
                .expiresAtEpochMs(expiresAtEpochMs)
                .signatureVersion(2)
                .bundleSignature(sig)
                .entries(entries)
                .revokedPassCodes(revokedCodes)
                .otpCodes(otpCodes)
                .otpSignature(otpSig)
                .build();
    }

    /** What {@code otpSignature} signs: the roster's identity and each pass's OTP hash, in pass order. */
    public static String buildOtpCanonical(Long communityId, String deviceId, Long rosterVersion, long serverEpochMs,
                                           List<OfflineOtpDto> otpCodes) {
        String base = communityId + "|" + Objects.toString(deviceId, "") + "|" + rosterVersion + "|" + serverEpochMs;
        return base + "|otp|" + (otpCodes == null ? List.<OfflineOtpDto>of() : otpCodes).stream()
                .sorted(java.util.Comparator.comparing(OfflineOtpDto::getEntityId))
                .map(o -> o.getEntityId() + "~" + o.getOtpHash())
                .collect(Collectors.joining(";"));
    }

    /**
     * Builds the v2 canonical payload binding the HMAC signature to every roster entry field
     * and sorted revoked pass codes so tampered offline bundles fail device verification.
     */
    public static String buildRosterCanonicalV2(
            Long communityId,
            String deviceId,
            Long rosterVersion,
            long serverEpochMs,
            List<SignedPreAuthEntryDto> entries,
            List<String> revokedCodes) {
        String base = communityId + "|" + Objects.toString(deviceId, "") + "|" + rosterVersion + "|" + serverEpochMs;
        String entriesCanonical = (entries == null ? List.<SignedPreAuthEntryDto>of() : entries).stream()
                .map(e -> String.join("~",
                        e.getEntityType() != null ? e.getEntityType().name() : "",
                        e.getEntityId() != null ? String.valueOf(e.getEntityId()) : "",
                        Objects.toString(e.getPassCode(), ""),
                        Objects.toString(e.getSubjectName(), ""),
                        Objects.toString(e.getFlatOrStop(), ""),
                        Objects.toString(e.getVehicleOrBusRef(), ""),
                        Objects.toString(e.getStatus(), ""),
                        Objects.toString(e.getValidFrom(), ""),
                        Objects.toString(e.getValidUntil(), ""),
                        e.isSingleUse() ? "1" : "0"))
                .collect(Collectors.joining(";"));
        String revokedCanonical = (revokedCodes == null ? List.<String>of() : revokedCodes).stream()
                .filter(Objects::nonNull)
                .sorted()
                .collect(Collectors.joining(","));
        return base + "|" + entriesCanonical + "|" + revokedCanonical;
    }

    /** True only for an entry signed with the key of a tablet registered in this community. */
    public boolean verifyDeviceEnvelopeSignature(GateOfflineDevice device, ClientMutationItem item) {
        if (device == null || item.getDeviceSignature() == null || item.getDeviceSignature().isBlank()) {
            return false;
        }
        String canonical = device.getDeviceId() + "|" + item.getClientMutationId() + "|"
                + (item.getLocalSeq() != null ? item.getLocalSeq() : 0L) + "|"
                + item.getEntityType() + "|"
                + (item.getPassCode() != null ? item.getPassCode() : "") + "|"
                + (item.getPassNonce() != null ? item.getPassNonce() : "");
        String expected = hmacSha256(device.getSigningSecret(), canonical);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                item.getDeviceSignature().trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)
        );
    }

    private static final String CHECK_OUT = "CHECK_OUT";

    private String visitorAction(ClientMutationItem item) {
        if (item.getEntityType() != SyncEntityType.VISITOR_PASS) return null;
        String action = extractField(item.getPayloadJson(), "action");
        return CHECK_OUT.equalsIgnoreCase(action) || "VISITOR_CHECK_OUT".equalsIgnoreCase(action) ? CHECK_OUT : "CHECK_IN";
    }

    /** The tablet's assigned gate wins over the name in the request. */
    private static String gateFor(GateOfflineDevice device, ClientMutationItem item) {
        if (device != null && device.isGateAssigned()) return device.getGateName();
        if (item.getGateName() != null) return item.getGateName();
        return device != null ? device.getGateName() : GateTabletService.UNASSIGNED;
    }

    @Transactional
    public ReconciliationOutcome reconcileGateMutation(
            Community community,
            AppUser guardUser,
            GateOfflineDevice device,
            String deviceId,
            ClientMutationItem item) {

        LocalDateTime occurredAt = item.getClientTimestamp() != null ? item.getClientTimestamp() : LocalDateTime.now();
        String gateName = gateFor(device, item);
        String passCode = item.getPassCode() != null ? item.getPassCode() : extractField(item.getPayloadJson(), "passCode");
        SyncStatus status = SyncStatus.APPLIED;
        boolean offlineOverride = false;
        String conflictReason = null;
        Long resolvedEntityId = item.getEntityId();

        if (item.getEntityType() == SyncEntityType.VISITOR_PASS) {
            Optional<VisitorPass> passOpt = resolveVisitorPass(item.getEntityId(), passCode);
            if (passOpt.isEmpty()) {
                status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                offlineOverride = true;
                conflictReason = "VISITOR_PASS_NOT_FOUND";
            } else {
                VisitorPass pass = passOpt.get();
                resolvedEntityId = pass.getId();
                if (pass.getCommunity() != null && !Objects.equals(pass.getCommunity().getId(), community.getId())) {
                    status = SyncStatus.REJECTED_REPLAY;
                    conflictReason = "CROSS_COMMUNITY_PASS_REJECTED";
                } else {
                    if (CHECK_OUT.equals(visitorAction(item))) {
                        if (pass.getStatus() == VisitorPass.PassStatus.CHECKED_IN) {
                            pass.setStatus(VisitorPass.PassStatus.CHECKED_OUT);
                            pass.setCheckedOutAt(occurredAt);
                            pass.setGateOut(gateName);
                            pass.setGuardOut(guardUser != null ? guardUser.getFullName() : deviceId);
                            visitorPassRepository.save(pass);
                        } else if (pass.getStatus() == VisitorPass.PassStatus.CHECKED_OUT) {
                            status = SyncStatus.CONFLICT_SERVER_WINS;
                            conflictReason = "ALREADY_CHECKED_OUT";
                        } else {
                            status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                            offlineOverride = true;
                            conflictReason = "CHECKOUT_CONFLICT_STATUS_" + pass.getStatus();
                        }
                    } else {
                        if (pass.getStatus() == VisitorPass.PassStatus.APPROVED) {
                            pass.setStatus(VisitorPass.PassStatus.CHECKED_IN);
                            pass.setCheckedInAt(occurredAt);
                            pass.setGateIn(gateName);
                            pass.setGuardIn(guardUser != null ? guardUser.getFullName() : deviceId);
                            visitorPassRepository.save(pass);
                        } else if (pass.getStatus() == VisitorPass.PassStatus.CHECKED_OUT
                                && pass.getCheckedOutAt() != null && pass.getCheckedOutAt().isAfter(occurredAt)) {
                            // Physical exit already recorded after offline entry: do NOT revert status to CHECKED_IN
                            status = SyncStatus.CONFLICT_SERVER_WINS;
                            offlineOverride = true;
                            conflictReason = "ENTRY_OUT_OF_ORDER_EXIT_ALREADY_RECORDED";
                        } else if (pass.getStatus() == VisitorPass.PassStatus.CHECKED_IN) {
                            status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                            offlineOverride = true;
                            conflictReason = "CONCURRENT_DUPLICATE_GATE_CHECKIN";
                        } else if (pass.getStatus() == VisitorPass.PassStatus.REJECTED
                                || pass.getStatus() == VisitorPass.PassStatus.DENIED
                                || pass.getStatus() == VisitorPass.PassStatus.CANCELLED
                                || pass.getStatus() == VisitorPass.PassStatus.EXPIRED) {
                            status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                            offlineOverride = true;
                            conflictReason = "PASS_" + pass.getStatus() + "_WHILE_OFFLINE";
                        }
                    }

                    visitorAuditLogRepository.save(VisitorAuditLog.builder()
                            .visitorPassId(pass.getId())
                            .visitorName(pass.getVisitorName())
                            .action("OFFLINE_SYNC_" + status.name())
                            .performedBy(guardUser != null ? guardUser.getFullName() : deviceId)
                            .details(conflictReason != null ? conflictReason : "Reconciled offline gate approval at " + gateName)
                            .timestamp(LocalDateTime.now())
                            .build());
                }
            }
        } else if (item.getEntityType() == SyncEntityType.SCHOOL_BUS_ENTRY) {
            Long childId = resolvedEntityId != null ? resolvedEntityId : parseLongField(item.getPayloadJson(), "childId");
            if (childId == null) {
                status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                offlineOverride = true;
                conflictReason = "MISSING_SCHOOL_BUS_CHILD_ID";
            } else {
                Optional<RegisteredChild> childOpt = registeredChildRepository.findById(childId);
                if (childOpt.isEmpty()) {
                    status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                    offlineOverride = true;
                    conflictReason = "SCHOOL_BUS_CHILD_NOT_FOUND";
                } else {
                    RegisteredChild child = childOpt.get();
                    resolvedEntityId = child.getId();
                    if (child.getCommunity() == null || !Objects.equals(child.getCommunity().getId(), community.getId())) {
                        return recordCrossCommunity(community, guardUser, device, deviceId, item, child.getId());
                    }
                    if (!"ACTIVE".equalsIgnoreCase(child.getStatus())) {
                        status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                        offlineOverride = true;
                        conflictReason = "CHILD_DEACTIVATED_WHILE_OFFLINE";
                    }
                    LocalDate tripDate = occurredAt.toLocalDate();
                    String direction = extractField(item.getPayloadJson(), "direction");
                    boolean isDrop = "DROP".equalsIgnoreCase(direction) || "RETURN".equalsIgnoreCase(direction);
                    BusTripLog tripLog = busTripLogRepository.findByChildIdAndTripDate(child.getId(), tripDate)
                            .orElseGet(() -> BusTripLog.builder()
                                    .childId(child.getId())
                                    .tripDate(tripDate)
                                    .busId(child.getBusId())
                                    .attendance("PRESENT")
                                    .build());

                    if (!isDrop && tripLog.getPickupTime() != null) {
                        status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                        offlineOverride = true;
                        conflictReason = conflictReason != null ? conflictReason : "DUPLICATE_MORNING_BUS_BOARDING";
                    } else if (isDrop && tripLog.getDropTime() != null) {
                        status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                        offlineOverride = true;
                        conflictReason = conflictReason != null ? conflictReason : "DUPLICATE_RETURN_BUS_DROP";
                    } else {
                        if (isDrop) tripLog.setDropTime(occurredAt);
                        else tripLog.setPickupTime(occurredAt);
                        if (guardUser != null && tripLog.getDriverName() == null) {
                            tripLog.setDriverName("Gate: " + gateName);
                        }
                        busTripLogRepository.save(tripLog);
                    }
                }
            }
        } else if (item.getEntityType() == SyncEntityType.DIGITAL_PASS) {
            Optional<DigitalPass> dpOpt = item.getEntityId() != null
                    ? digitalPassRepository.findById(item.getEntityId())
                    : (passCode != null ? digitalPassRepository.findByToken(passCode) : Optional.empty());
            if (dpOpt.isEmpty()) {
                status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                offlineOverride = true;
                conflictReason = "DIGITAL_PASS_NOT_FOUND";
            } else {
                DigitalPass dp = dpOpt.get();
                if (!Objects.equals(dp.getCommunityId(), community.getId())) {
                    return recordCrossCommunity(community, guardUser, device, deviceId, item, dp.getId());
                }
                resolvedEntityId = dp.getId();
                if (dp.getStatus() == PassStatus.REVOKED || dp.getStatus() == PassStatus.EXPIRED) {
                    status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                    offlineOverride = true;
                    conflictReason = "DIGITAL_PASS_" + dp.getStatus() + "_WHILE_OFFLINE";
                } else if (dp.getStatus() == PassStatus.USED
                        && (dp.getPassType() == PassType.DELIVERY || dp.getPassType() == PassType.GUEST)) {
                    status = SyncStatus.CONFLICT_ANOMALY_LOGGED;
                    offlineOverride = true;
                    conflictReason = "SINGLE_USE_DIGITAL_PASS_ALREADY_USED";
                } else if (dp.getPassType() == PassType.DELIVERY || dp.getPassType() == PassType.GUEST) {
                    dp.setStatus(PassStatus.USED);
                    dp.setUsedAt(Instant.now());
                    dp.setUsedByGuard(guardUser != null ? guardUser.getId() : null);
                    digitalPassRepository.save(dp);
                }
            }
        }

        // Persist immutable GateEntryAudit fact unless already recorded for this mutation
        if (auditRepository.findByDeviceIdAndClientMutationId(deviceId, item.getClientMutationId()).isEmpty()) {
            auditRepository.save(GateEntryAudit.builder()
                    .community(community)
                    .deviceId(deviceId)
                    .localSeq(item.getLocalSeq())
                    .clientMutationId(item.getClientMutationId())
                    .entityType(item.getEntityType())
                    .entityId(resolvedEntityId)
                    .action(visitorAction(item))
                    .passCode(passCode)
                    .passNonce(item.getPassNonce())
                    .gateName(gateName)
                    .guardUserId(guardUser != null ? guardUser.getId() : null)
                    .occurredAt(occurredAt)
                    .reconciledAt(LocalDateTime.now())
                    .syncStatus(status)
                    .offlineOverride(offlineOverride)
                    .conflictReason(conflictReason)
                    .deviceSignature(item.getDeviceSignature())
                    .resolved(status == SyncStatus.APPLIED)
                    .build());
        }

        if (device != null && item.getLocalSeq() != null && item.getLocalSeq() > device.getLastSeq()) {
            device.setLastSeq(item.getLocalSeq());
            device.setLastSeenAt(LocalDateTime.now());
            if (guardUser != null) device.setLastUserId(guardUser.getId());
            deviceRepository.save(device);
        }

        return new ReconciliationOutcome(
                status,
                resolvedEntityId,
                offlineOverride,
                conflictReason,
                status != SyncStatus.APPLIED
        );
    }

    private ReconciliationOutcome recordCrossCommunity(
            Community community, AppUser guardUser, GateOfflineDevice device, String deviceId,
            ClientMutationItem item, Long entityId) {
        String reason = "CROSS_COMMUNITY_PASS_REJECTED";
        recordReplayRejectionAudit(community, guardUser, device, deviceId, item, reason);
        return new ReconciliationOutcome(SyncStatus.REJECTED_REPLAY, entityId, false, reason, true);
    }

    @Transactional
    public void recordReplayRejectionAudit(
            Community community, AppUser guardUser, GateOfflineDevice device, String deviceId,
            ClientMutationItem item, String reason) {
        if (auditRepository.findByDeviceIdAndClientMutationId(deviceId, item.getClientMutationId()).isPresent()) {
            return;
        }
        String passCode = item.getPassCode() != null ? item.getPassCode() : extractField(item.getPayloadJson(), "passCode");
        auditRepository.save(GateEntryAudit.builder()
                .community(community)
                .deviceId(deviceId)
                .localSeq(item.getLocalSeq())
                .clientMutationId(item.getClientMutationId())
                .entityType(item.getEntityType())
                .entityId(item.getEntityId())
                .action(visitorAction(item))
                .passCode(passCode)
                .passNonce(null) // keep original consumed nonce intact; do not violate unique nonce index
                .gateName(gateFor(device, item))
                .guardUserId(guardUser != null ? guardUser.getId() : null)
                .occurredAt(item.getClientTimestamp() != null ? item.getClientTimestamp() : LocalDateTime.now())
                .reconciledAt(LocalDateTime.now())
                .syncStatus(SyncStatus.REJECTED_REPLAY)
                .offlineOverride(false)
                .conflictReason(reason)
                .deviceSignature(item.getDeviceSignature())
                .resolved(false)
                .build());
    }

    @Transactional(readOnly = true)
    public List<GateAnomalyDto> getUnresolvedAnomalies(Long communityId) {
        List<GateEntryAudit> audits = auditRepository.findTop200ByCommunityIdAndResolvedFalseAndSyncStatusInOrderByReconciledAtDesc(
                communityId,
                List.of(SyncStatus.CONFLICT_ANOMALY_LOGGED, SyncStatus.CONFLICT_SERVER_WINS, SyncStatus.REJECTED_REPLAY)
        );
        Map<SyncEntityType, Map<Long, String>> names = subjectNames(communityId, audits);
        return audits.stream().map(audit -> {
            GateAnomalyDto dto = toAnomalyDto(audit);
            dto.setSubjectName(audit.getEntityId() == null ? null
                    : names.getOrDefault(audit.getEntityType(), Map.of()).get(audit.getEntityId()));
            return dto;
        }).toList();
    }

    /** Names by entry type and ID, only for this community: a refused entry can point at another community's pass. */
    private Map<SyncEntityType, Map<Long, String>> subjectNames(Long communityId, List<GateEntryAudit> audits) {
        Map<SyncEntityType, Set<Long>> ids = audits.stream()
                .filter(audit -> audit.getEntityId() != null)
                .collect(Collectors.groupingBy(GateEntryAudit::getEntityType,
                        Collectors.mapping(GateEntryAudit::getEntityId, Collectors.toSet())));
        Map<SyncEntityType, Map<Long, String>> names = new EnumMap<>(SyncEntityType.class);
        ids.forEach((type, wanted) -> {
            Map<Long, String> found = new HashMap<>();
            switch (type) {
                case VISITOR_PASS -> visitorPassRepository.findAllById(wanted).stream()
                        .filter(p -> p.getCommunity() != null && communityId.equals(p.getCommunity().getId()))
                        .forEach(p -> found.put(p.getId(), p.getVisitorName()));
                case DIGITAL_PASS -> digitalPassRepository.findAllById(wanted).stream()
                        .filter(p -> communityId.equals(p.getCommunityId()))
                        .forEach(p -> found.put(p.getId(), p.getVisitorName()));
                case SCHOOL_BUS_ENTRY -> registeredChildRepository.findAllById(wanted).stream()
                        .filter(c -> c.getCommunity() != null && communityId.equals(c.getCommunity().getId()))
                        .forEach(c -> found.put(c.getId(), c.getName()));
                default -> { }
            }
            names.put(type, found);
        });
        return names;
    }

    @Transactional
    public GateAnomalyDto resolveAnomaly(Long communityId, Long auditId, Long resolverUserId, String note) {
        GateEntryAudit audit = auditRepository.findById(auditId)
                .orElseThrow(() -> new ResourceNotFoundException("GateEntryAudit", auditId));
        if (!Objects.equals(audit.getCommunity().getId(), communityId)) {
            throw new IllegalArgumentException("Anomaly does not belong to community " + communityId);
        }
        if (audit.isResolved()) return toAnomalyDto(audit); // keep who reviewed it first
        audit.setResolved(true);
        audit.setResolvedBy(resolverUserId);
        audit.setResolvedAt(LocalDateTime.now());
        audit.setResolutionNote(note == null || note.isBlank() ? null : note.strip().substring(0, Math.min(note.strip().length(), 500)));
        return toAnomalyDto(auditRepository.save(audit));
    }

    /**
     * Records the entry or exit that really happened, for an offline visitor entry the server
     * refused because the pass's status did not fit, then marks it reviewed. Only those
     * refusals can be corrected this way: a suspect tablet, a replay or another society's pass
     * stays refused. The visitor log says the office recorded it.
     */
    @Transactional
    public GateAnomalyDto recordFromAnomaly(Long communityId, Long auditId, Long adminUserId, String adminName, String note) {
        GateEntryAudit audit = auditRepository.findById(auditId)
                .orElseThrow(() -> new ResourceNotFoundException("GateEntryAudit", auditId));
        if (!Objects.equals(audit.getCommunity().getId(), communityId)) {
            throw new IllegalArgumentException("Anomaly does not belong to community " + communityId);
        }
        if (audit.isResolved()) throw new IllegalStateException("This entry has already been reviewed.");
        String reason = audit.getConflictReason() == null ? "" : audit.getConflictReason();
        boolean exitNotEntered = reason.startsWith("CHECKOUT_CONFLICT_STATUS_");
        boolean letInOffline = reason.matches("PASS_[A-Z]+_WHILE_OFFLINE");
        boolean entryAfterExit = reason.equals("ENTRY_OUT_OF_ORDER_EXIT_ALREADY_RECORDED");
        if (audit.getEntityType() != SyncEntityType.VISITOR_PASS || !(exitNotEntered || letInOffline || entryAfterExit)) {
            throw new IllegalStateException("This entry cannot be recorded; mark it reviewed instead.");
        }
        VisitorPass pass = resolveVisitorPass(audit.getEntityId(), audit.getPassCode())
                .filter(p -> p.getCommunity() != null && Objects.equals(p.getCommunity().getId(), communityId))
                .orElseThrow(() -> new IllegalStateException("The visitor pass is no longer there."));
        LocalDateTime when = audit.getOccurredAt();
        String by = (adminName == null || adminName.isBlank() ? "Office" : adminName.strip()) + " (recorded later)";
        String recorded;
        if (exitNotEntered) {
            if (pass.getStatus() == VisitorPass.PassStatus.CHECKED_OUT) throw new IllegalStateException("The visitor is already recorded as having left.");
            pass.setStatus(VisitorPass.PassStatus.CHECKED_OUT);
            pass.setCheckedOutAt(when);
            pass.setGateOut(audit.getGateName());
            pass.setGuardOut(by);
            recorded = "OFFICE_RECORDED_EXIT";
        } else if (letInOffline) {
            if (pass.getStatus() == VisitorPass.PassStatus.CHECKED_IN || pass.getStatus() == VisitorPass.PassStatus.CHECKED_OUT) {
                throw new IllegalStateException("The visitor's entry is already recorded.");
            }
            pass.setStatus(VisitorPass.PassStatus.CHECKED_IN);
            pass.setCheckedInAt(when);
            pass.setGateIn(audit.getGateName());
            pass.setGuardIn(by);
            recorded = "OFFICE_RECORDED_ENTRY";
        } else {
            if (pass.getCheckedInAt() != null) throw new IllegalStateException("The visitor's entry is already recorded.");
            pass.setCheckedInAt(when);
            pass.setGateIn(audit.getGateName());
            pass.setGuardIn(by);
            recorded = "OFFICE_RECORDED_ENTRY";
        }
        visitorPassRepository.save(pass);
        visitorAuditLogRepository.save(VisitorAuditLog.builder()
                .visitorPassId(pass.getId())
                .visitorName(pass.getVisitorName())
                .action(recorded)
                .performedBy(by)
                .details("From refused offline entry " + auditId + " (" + reason + ")")
                .timestamp(LocalDateTime.now())
                .build());
        String why = note == null || note.isBlank() ? "Recorded the " + (exitNotEntered ? "exit" : "entry") : note;
        return resolveAnomaly(communityId, auditId, adminUserId, why);
    }

    private GateAnomalyDto toAnomalyDto(GateEntryAudit a) {
        return GateAnomalyDto.builder()
                .id(a.getId())
                .deviceId(a.getDeviceId())
                .localSeq(a.getLocalSeq())
                .clientMutationId(a.getClientMutationId())
                .entityType(a.getEntityType())
                .entityId(a.getEntityId())
                .guardUserId(a.getGuardUserId())
                .action(a.getAction())
                .passCode(a.getPassCode())
                .passNonce(a.getPassNonce())
                .gateName(a.getGateName())
                .occurredAt(a.getOccurredAt())
                .reconciledAt(a.getReconciledAt())
                .syncStatus(a.getSyncStatus())
                .offlineOverride(a.isOfflineOverride())
                .conflictReason(a.getConflictReason())
                .resolved(a.isResolved())
                .resolutionNote(a.getResolutionNote())
                .build();
    }

    private Optional<VisitorPass> resolveVisitorPass(Long entityId, String passCode) {
        if (entityId != null) {
            Optional<VisitorPass> byId = visitorPassRepository.findById(entityId);
            if (byId.isPresent()) return byId;
        }
        if (passCode != null && !passCode.isBlank()) {
            return visitorPassRepository.findByPassCode(passCode.trim());
        }
        return Optional.empty();
    }

    private String extractField(String json, String field) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(json);
            return node.hasNonNull(field) ? node.get(field).asText() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private Long parseLongField(String json, String field) {
        String val = extractField(json, field);
        if (val == null || val.isBlank()) return null;
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String hmacSha256(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC computation failed", e);
        }
    }

    public record ReconciliationOutcome(
            SyncStatus status,
            Long entityId,
            boolean offlineOverride,
            String conflictReason,
            boolean anomalyLogged) {}
}
