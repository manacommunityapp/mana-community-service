package com.manacommunity.api.telephony.intercom.service;

import com.manacommunity.api.devices.entity.SmartDevice;
import com.manacommunity.api.devices.repository.SmartDeviceRepository;
import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.gate.adapter.BarrierCommand;
import com.manacommunity.api.gate.adapter.HardwareType;
import com.manacommunity.api.gate.service.GateHardwareDispatcher;
import com.manacommunity.api.notification.orchestrator.NotificationDtos;
import com.manacommunity.api.notification.orchestrator.NotificationEnums;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.securityops.entity.CommunitySecurityRecord;
import com.manacommunity.api.securityops.repository.CommunitySecurityRecordRepository;
import com.manacommunity.api.telephony.intercom.model.ForkedDeviceDto;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.visitor.service.VisitorPassService;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * End-to-end backend service backing the mobile/web {@code /api/intercom/**} endpoints.
 * Persists intercom call logs in {@link CommunitySecurityRecord} ({@code INTERCOM_CALL}),
 * reads gate intercom endpoints from {@link SmartDeviceRepository}, coordinates parallel
 * household ringing via {@link VoipSignalingOrchestrator}, and dispatches remote gate
 * unlock commands through {@link GateHardwareDispatcher}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntercomGatewayService {

    public static final String RECORD_TYPE_INTERCOM_CALL = "INTERCOM_CALL";

    private final SmartDeviceRepository smartDeviceRepository;
    private final CommunitySecurityRecordRepository securityRecordRepository;
    private final AppUserRepository userRepository;
    private final VoipSignalingOrchestrator voipSignalingOrchestrator;

    @Autowired(required = false)
    private GateHardwareDispatcher gateHardwareDispatcher;

    @Autowired(required = false)
    private UnifiedNotificationService unifiedNotificationService;

    @Autowired(required = false)
    private VisitorPassService visitorPassService;

    @Data
    @Builder
    public static class IntercomDeviceDto {
        private Long id;
        private String deviceCode;
        private String deviceName;
        private String location;
        private String deviceType; // MAIN_GATE | LOBBY | FLAT_DOOR | DELIVERY_POINT
        private String status;     // ONLINE | OFFLINE | BUSY
        private String snapshotUrl;
    }

    @Data
    @Builder
    public static class IntercomCallDto {
        private Long id;
        private String callUid;
        private Long deviceId;
        private String deviceName;
        private String deviceLocation;
        private String callerName;
        private String callerPhone;
        private String visitorPassCode;
        private String status; // RINGING | ANSWERED | MISSED | DECLINED | ENDED
        private String initiatedAt;
        private String answeredAt;
        private String endedAt;
        private String snapshotUrl;
        private String streamUrl;
        private boolean isVideoEnabled;
    }

    @Transactional(readOnly = true)
    public List<IntercomDeviceDto> listDevices(AppUser caller) {
        Long communityId = requireCommunityId(caller);
        return smartDeviceRepository.findByCommunityId(communityId).stream()
                .filter(this::isIntercomOrGateDevice)
                .map(this::toDeviceDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<IntercomCallDto> listRecentCalls(AppUser caller, boolean isGuardOrAdmin, int limit) {
        Long communityId = requireCommunityId(caller);
        int bounded = Math.min(Math.max(limit, 1), 100);
        List<CommunitySecurityRecord> all = securityRecordRepository
                .findByCommunityIdAndRecordTypeOrderByCreatedAtDesc(communityId, RECORD_TYPE_INTERCOM_CALL);
        return all.stream()
                .filter(rec -> isGuardOrAdmin || belongsToHousehold(caller, rec))
                .limit(bounded)
                .map(this::toCallDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public IntercomCallDto getActiveCall(AppUser caller) {
        Long communityId = requireCommunityId(caller);
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(5);
        return securityRecordRepository
                .findByCommunityIdAndRecordTypeOrderByCreatedAtDesc(communityId, RECORD_TYPE_INTERCOM_CALL)
                .stream()
                .filter(rec -> "RINGING".equalsIgnoreCase(rec.getStatus()))
                .filter(rec -> rec.getCreatedAt() != null && rec.getCreatedAt().isAfter(cutoff))
                .filter(rec -> belongsToHousehold(caller, rec))
                .findFirst()
                .map(this::toCallDto)
                .orElse(null);
    }

    @Transactional
    public IntercomCallDto initiateCall(AppUser guard, Long deviceId, String flatNumber,
                                        String callerName, String callerPhone, String visitorPassCode) {
        Long communityId = requireCommunityId(guard);
        if (flatNumber == null || flatNumber.isBlank()) {
            throw new IllegalArgumentException("flatNumber is required to initiate an intercom call");
        }

        SmartDevice device = deviceId != null
                ? smartDeviceRepository.findById(deviceId)
                        .filter(d -> communityId.equals(d.getCommunityId()))
                        .orElse(null)
                : null;

        List<AppUser> flatResidents = userRepository.findByCommunityIdAndFlatNoQuery(communityId, flatNumber.trim());
        AppUser primaryResident = flatResidents.isEmpty() ? null : flatResidents.get(0);

        List<ForkedDeviceDto> forked = flatResidents.stream()
                .filter(Objects::nonNull)
                .map(u -> ForkedDeviceDto.builder()
                        .deviceId("user-" + u.getId())
                        .residentId(u.getId())
                        .residentName(u.getFullName())
                        .platform(ForkedDeviceDto.Platform.ANDROID)
                        .build())
                .toList();

        var session = voipSignalingOrchestrator.initiateParallelRing(
                flatNumber.trim(),
                communityId,
                "GUARD_INTERCOM",
                guard.getFullName(),
                callerName != null ? callerName : "Gate Visitor",
                forked
        );

        String deviceName = device != null ? device.getDeviceName() : "Main Gate Intercom";
        String deviceLocation = device != null ? device.getLocation() : "Main Gate";
        String meta = encodeNotes(session.getCallId(), device != null ? device.getId() : 0L,
                deviceName, flatNumber.trim(), visitorPassCode, null, null);

        CommunitySecurityRecord record = securityRecordRepository.save(CommunitySecurityRecord.builder()
                .community(guard.getCommunity())
                .actor(guard)
                .resident(primaryResident)
                .recordType(RECORD_TYPE_INTERCOM_CALL)
                .name(callerName != null && !callerName.isBlank() ? callerName : "Gate Visitor")
                .phone(callerPhone)
                .purpose(visitorPassCode)
                .location(deviceLocation)
                .status("RINGING")
                .notes(meta)
                .build());

        // Fan out urgent push + STOMP notification to every resident in the flat
        if (unifiedNotificationService != null) {
            for (AppUser target : flatResidents) {
                if (target == null || target.getId() == null) continue;
                try {
                    Map<String, Object> data = new HashMap<>();
                    data.put("type", "INTERCOM_CALL");
                    data.put("callId", record.getId());
                    data.put("callUid", session.getCallId());
                    data.put("deviceName", deviceName);
                    data.put("callerName", record.getName());
                    data.put("flatNumber", flatNumber.trim());

                    var notifReq = NotificationDtos.UnifiedNotificationRequest.builder()
                            .recipientUserId(target.getId())
                            .category(NotificationEnums.NotificationCategory.GATE_ACCESS)
                            .priority(NotificationEnums.NotificationPriority.CRITICAL)
                            .strategy(NotificationEnums.DeliveryStrategy.PREFERENCE_BASED)
                            .explicitChannels(List.of(
                                    NotificationEnums.NotificationChannel.IN_APP,
                                    NotificationEnums.NotificationChannel.PUSH))
                            .title("Incoming Gate Intercom")
                            .body(record.getName() + " is calling from " + deviceName + " (" + deviceLocation + ")")
                            .data(data)
                            .actionUrl("/visitors/intercom")
                            .build();
                    unifiedNotificationService.orchestrate(notifReq);
                } catch (Exception ex) {
                    log.warn("Failed to notify resident {} for intercom call {}: {}",
                            target.getId(), record.getId(), ex.getMessage());
                }
            }
        }

        return toCallDto(record);
    }

    @Transactional
    public IntercomCallDto answerCall(AppUser caller, Long callId, String action, boolean isGuardOrAdmin) {
        CommunitySecurityRecord rec = loadAuthorizedCall(caller, callId, isGuardOrAdmin);
        String normalizedAction = action != null ? action.trim().toUpperCase(Locale.ROOT) : "";

        if (!"RINGING".equalsIgnoreCase(rec.getStatus())) {
            throw new InvalidStateTransitionException("IntercomCall", rec.getStatus(), normalizedAction);
        }

        Map<String, String> meta = parseNotes(rec.getNotes());
        String callUid = meta.getOrDefault("callUid", "CALL-" + rec.getId());
        String nowIso = LocalDateTime.now().toString();

        if ("ANSWER".equals(normalizedAction)) {
            var voipResult = voipSignalingOrchestrator.answerCall(callUid, "user-" + caller.getId());
            if (voipSignalingOrchestrator.getCallSession(callUid) != null && !voipResult.isSuccess()) {
                throw new InvalidStateTransitionException("IntercomCall", "ANSWERED", "ANSWER");
            }
            rec.setStatus("ANSWERED");
            meta.put("answeredAt", nowIso);
        } else if ("DECLINE".equals(normalizedAction)) {
            voipSignalingOrchestrator.terminateCall(callUid, "DECLINED_BY_RESIDENT");
            rec.setStatus("DECLINED");
            meta.put("endedAt", nowIso);
        } else {
            throw new IllegalArgumentException("Unsupported answer action: " + action);
        }

        rec.setNotes(serializeNotes(meta));
        return toCallDto(securityRecordRepository.save(rec));
    }

    @Transactional
    public Map<String, Object> performCallAction(AppUser caller, Long callId, String action,
                                                 String reason, boolean isGuardOrAdmin) {
        CommunitySecurityRecord rec = loadAuthorizedCall(caller, callId, isGuardOrAdmin);
        String normalizedAction = action != null ? action.trim().toUpperCase(Locale.ROOT) : "";
        Map<String, String> meta = parseNotes(rec.getNotes());
        String callUid = meta.getOrDefault("callUid", "CALL-" + rec.getId());
        String passCode = rec.getPurpose();

        switch (normalizedAction) {
            case "UNLOCK_GATE" -> {
                Long deviceId = parseLong(meta.get("deviceId"));
                dispatchBarrierUnlock(caller, deviceId, "Intercom UNLOCK_GATE for call " + callId);
                approveLinkedVisitorPass(caller, passCode, true);
                voipSignalingOrchestrator.terminateCall(callUid, "UNLOCKED_GATE");
                rec.setStatus("ENDED");
                meta.put("endedAt", LocalDateTime.now().toString());
                rec.setNotes(serializeNotes(meta));
                securityRecordRepository.save(rec);
                return Map.of("success", true, "message", "Gate unlock command dispatched.");
            }
            case "DENY_ENTRY" -> {
                approveLinkedVisitorPass(caller, passCode, false);
                voipSignalingOrchestrator.terminateCall(callUid, reason != null ? reason : "ENTRY_DENIED");
                rec.setStatus("DECLINED");
                meta.put("endedAt", LocalDateTime.now().toString());
                rec.setNotes(serializeNotes(meta));
                securityRecordRepository.save(rec);
                return Map.of("success", true, "message", "Visitor entry denied.");
            }
            case "END_CALL" -> {
                voipSignalingOrchestrator.terminateCall(callUid, "ENDED_BY_USER");
                rec.setStatus("ENDED");
                meta.put("endedAt", LocalDateTime.now().toString());
                rec.setNotes(serializeNotes(meta));
                securityRecordRepository.save(rec);
                return Map.of("success", true, "message", "Call ended.");
            }
            default -> throw new IllegalArgumentException("Unsupported call action: " + action);
        }
    }

    @Transactional
    public Map<String, Object> unlockGateRemote(AppUser caller, Long deviceId) {
        Long communityId = requireCommunityId(caller);
        SmartDevice device = smartDeviceRepository.findById(deviceId)
                .filter(d -> communityId.equals(d.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("IntercomDevice", deviceId));
        dispatchBarrierUnlock(caller, device.getId(), "Remote unlock via intercom for " + device.getDeviceName());
        return Map.of("success", true, "deviceId", device.getId(), "deviceName", device.getDeviceName());
    }

    private void dispatchBarrierUnlock(AppUser caller, Long deviceId, String reason) {
        if (gateHardwareDispatcher == null) return;
        try {
            String gateId = deviceId != null && deviceId > 0 ? "DEVICE-" + deviceId : "MAIN_GATE";
            BarrierCommand cmd = BarrierCommand.builder()
                    .communityId(requireCommunityId(caller))
                    .gateId(gateId)
                    .action("OPEN")
                    .reason(reason)
                    .triggeredBy(caller.getFullName() != null ? caller.getFullName() : "Resident-" + caller.getId())
                    .build();
            gateHardwareDispatcher.issueCommand(HardwareType.BOOM_BARRIER, cmd);
        } catch (Exception ex) {
            log.warn("Gate hardware unlock dispatch failed for device {}: {}", deviceId, ex.getMessage());
        }
    }

    private void approveLinkedVisitorPass(AppUser caller, String passCode, boolean approve) {
        if (visitorPassService == null || passCode == null || passCode.isBlank()) return;
        try {
            var pass = visitorPassService.getByPassCode(passCode.trim());
            if ("PENDING".equalsIgnoreCase(pass.getStatus())) {
                if (approve) {
                    visitorPassService.approvePass(pass.getId(), caller);
                } else {
                    visitorPassService.denyPass(pass.getId(), caller.getFullName());
                }
            }
        } catch (Exception ex) {
            log.debug("No pending visitor pass updated for intercom passCode={}: {}", passCode, ex.getMessage());
        }
    }

    private CommunitySecurityRecord loadAuthorizedCall(AppUser caller, Long callId, boolean isGuardOrAdmin) {
        Long communityId = requireCommunityId(caller);
        CommunitySecurityRecord rec = securityRecordRepository.findById(callId)
                .filter(r -> RECORD_TYPE_INTERCOM_CALL.equals(r.getRecordType()))
                .filter(r -> r.getCommunity() != null && communityId.equals(r.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("IntercomCall", callId));
        if (!isGuardOrAdmin && !belongsToHousehold(caller, rec)) {
            throw new UnauthorizedActionException("You are not authorized to act on this intercom call");
        }
        return rec;
    }

    private boolean belongsToHousehold(AppUser user, CommunitySecurityRecord rec) {
        if (rec.getResident() != null && user.getId() != null && user.getId().equals(rec.getResident().getId())) {
            return true;
        }
        String userFlat = user.getFlatNo() != null ? user.getFlatNo().trim() : "";
        if (userFlat.isEmpty()) return false;
        String recFlat = parseNotes(rec.getNotes()).getOrDefault("flatNumber", "");
        if (!recFlat.isEmpty() && recFlat.equalsIgnoreCase(userFlat)) {
            return true;
        }
        return rec.getResident() != null && rec.getResident().getFlatNo() != null
                && rec.getResident().getFlatNo().trim().equalsIgnoreCase(userFlat);
    }

    private boolean isIntercomOrGateDevice(SmartDevice device) {
        String type = device.getDeviceType() != null ? device.getDeviceType().toUpperCase(Locale.ROOT) : "";
        return type.contains("INTERCOM") || type.contains("GATE") || type.contains("BARRIER")
                || type.contains("LOCK") || type.contains("LOBBY") || type.contains("DOOR")
                || type.contains("CAMERA") || type.contains("TURNSTILE");
    }

    private IntercomDeviceDto toDeviceDto(SmartDevice d) {
        String rawType = d.getDeviceType() != null ? d.getDeviceType().toUpperCase(Locale.ROOT) : "";
        String mappedType;
        if (rawType.contains("LOBBY")) mappedType = "LOBBY";
        else if (rawType.contains("DOOR") || rawType.contains("LOCK")) mappedType = "FLAT_DOOR";
        else if (rawType.contains("DELIVERY")) mappedType = "DELIVERY_POINT";
        else mappedType = "MAIN_GATE";

        return IntercomDeviceDto.builder()
                .id(d.getId())
                .deviceCode("DEV-" + d.getId())
                .deviceName(d.getDeviceName())
                .location(d.getLocation())
                .deviceType(mappedType)
                .status(d.isOnline() ? "ONLINE" : "OFFLINE")
                .snapshotUrl(null)
                .build();
    }

    private IntercomCallDto toCallDto(CommunitySecurityRecord rec) {
        Map<String, String> meta = parseNotes(rec.getNotes());
        String status = rec.getStatus() != null ? rec.getStatus().toUpperCase(Locale.ROOT) : "ENDED";
        if (!Set.of("RINGING", "ANSWERED", "MISSED", "DECLINED", "ENDED").contains(status)) {
            status = "ENDED";
        }
        return IntercomCallDto.builder()
                .id(rec.getId())
                .callUid(meta.getOrDefault("callUid", "CALL-" + rec.getId()))
                .deviceId(parseLong(meta.get("deviceId")))
                .deviceName(meta.getOrDefault("deviceName", "Main Gate Intercom"))
                .deviceLocation(rec.getLocation() != null ? rec.getLocation() : "Main Gate")
                .callerName(rec.getName())
                .callerPhone(rec.getPhone())
                .visitorPassCode(rec.getPurpose())
                .status(status)
                .initiatedAt(rec.getCreatedAt() != null ? rec.getCreatedAt().toString() : LocalDateTime.now().toString())
                .answeredAt(meta.get("answeredAt"))
                .endedAt(meta.get("endedAt"))
                .snapshotUrl(null)
                .streamUrl(null)
                .isVideoEnabled(false)
                .build();
    }

    private static Long requireCommunityId(AppUser user) {
        if (user == null || user.getCommunity() == null || user.getCommunity().getId() == null) {
            throw new UnauthorizedActionException("Caller is not associated with a community");
        }
        return user.getCommunity().getId();
    }

    private static String encodeNotes(String callUid, Long deviceId, String deviceName, String flatNumber,
                                      String passCode, String answeredAt, String endedAt) {
        Map<String, String> map = new LinkedHashMap<>();
        if (callUid != null) map.put("callUid", callUid);
        if (deviceId != null) map.put("deviceId", String.valueOf(deviceId));
        if (deviceName != null) map.put("deviceName", deviceName);
        if (flatNumber != null) map.put("flatNumber", flatNumber);
        if (passCode != null && !passCode.isBlank()) map.put("passCode", passCode);
        if (answeredAt != null) map.put("answeredAt", answeredAt);
        if (endedAt != null) map.put("endedAt", endedAt);
        return serializeNotes(map);
    }

    private static String serializeNotes(Map<String, String> map) {
        StringBuilder sb = new StringBuilder();
        for (var e : map.entrySet()) {
            if (e.getValue() == null) continue;
            if (!sb.isEmpty()) sb.append(';');
            sb.append(e.getKey()).append('=').append(e.getValue().replace(";", " "));
        }
        return sb.toString();
    }

    private static Map<String, String> parseNotes(String notes) {
        Map<String, String> map = new LinkedHashMap<>();
        if (notes == null || notes.isBlank()) return map;
        for (String part : notes.split(";")) {
            int idx = part.indexOf('=');
            if (idx > 0) {
                map.put(part.substring(0, idx).trim(), part.substring(idx + 1).trim());
            }
        }
        return map;
    }

    private static Long parseLong(String val) {
        if (val == null || val.isBlank()) return 0L;
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
