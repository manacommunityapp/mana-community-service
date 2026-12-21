package com.manacommunity.api.sync;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sync.dto.SyncDtos.GateTabletDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** Which gate each guard tablet stands at, and therefore which gate its entries are recorded against. */
@Slf4j
@Service
@RequiredArgsConstructor
public class GateTabletService {

    /** Sent by the guard app with every gate action. */
    public static final String DEVICE_HEADER = "X-Gate-Device";

    /** Recorded when a tablet has no gate yet, so the gap shows up instead of looking like a real gate. */
    public static final String UNASSIGNED = "Unassigned tablet";

    private final GateOfflineDeviceRepository deviceRepository;
    private final com.manacommunity.api.user.repository.AppUserRepository users;

    /**
     * The gate to record for an action. Apps released before tablets had gates send no
     * device ID, so their own {@code claimedGate} is kept.
     *
     * @throws GateTabletBlockedException if an admin has blocked the tablet
     */
    @Transactional(readOnly = true)
    public String resolveGate(Long communityId, String deviceId, String claimedGate) {
        if (deviceId == null || deviceId.isBlank()) return claimedGate;
        GateOfflineDevice device = deviceRepository.findByCommunityIdAndDeviceId(communityId, deviceId.trim()).orElse(null);
        if (device == null) return UNASSIGNED;
        device.requireActive();
        return device.isGateAssigned() ? device.getGateName() : UNASSIGNED;
    }

    @Transactional(readOnly = true)
    public List<GateTabletDto> list(Long communityId) {
        return deviceRepository.findByCommunityIdOrderByLastSeenAtDesc(communityId).stream()
                .map(GateTabletService::toDto)
                .toList();
    }

    @Transactional
    public GateTabletDto assignGate(Long communityId, String deviceId, String gateName, Long assignedBy) {
        GateOfflineDevice device = find(communityId, deviceId);
        String previous = device.isGateAssigned() ? device.getGateName() : UNASSIGNED;
        device.setGateName(gateName.trim());
        device.setGateAssignedAt(LocalDateTime.now());
        device.setGateAssignedBy(assignedBy);
        log.info("Gate tablet {} in community {} moved from '{}' to '{}' by user {}",
                deviceId, communityId, previous, device.getGateName(), assignedBy);
        return toDto(deviceRepository.save(device));
    }

    /**
     * A blocked tablet may be lost or stolen while its guard is still signed in on it, so the
     * guard who last used it is signed out everywhere; they sign in again on a working device.
     */
    private void signOutGuard(GateOfflineDevice device, Long communityId) {
        if (device.getLastUserId() == null || users == null) return;
        users.findById(device.getLastUserId())
                .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                .ifPresent(u -> {
                    u.setTokenInvalidatedBefore(LocalDateTime.now());
                    users.save(u);
                    log.info("Signed out guard {} because tablet {} was blocked", u.getId(), device.getDeviceId());
                });
    }

    /** Blocking also replaces the signing key, so a key copied off a lost tablet stays useless after it is unblocked. */
    @Transactional
    public GateTabletDto setBlocked(Long communityId, String deviceId, boolean blocked, Long changedBy) {
        GateOfflineDevice device = find(communityId, deviceId);
        // Unblocking a waiting tablet approves it; blocking one refuses it.
        boolean change = blocked ? !GateOfflineDevice.BLOCKED.equalsIgnoreCase(device.getStatus()) : !device.isActive();
        if (change) {
            boolean wasActive = device.isActive();
            device.setStatus(blocked ? GateOfflineDevice.BLOCKED : GateOfflineDevice.ACTIVE);
            device.setStatusChangedAt(LocalDateTime.now());
            device.setStatusChangedBy(changedBy);
            if (blocked) device.setSigningSecret(GateOfflineSecurityService.newSigningSecret());
            if (blocked && wasActive) signOutGuard(device, communityId);
            log.info("Gate tablet {} in community {} {} by user {}",
                    deviceId, communityId, blocked ? "blocked" : "unblocked", changedBy);
            device = deviceRepository.save(device);
        }
        return toDto(device);
    }

    private GateOfflineDevice find(Long communityId, String deviceId) {
        return deviceRepository.findByCommunityIdAndDeviceId(communityId, deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("GateOfflineDevice", deviceId));
    }

    private static GateTabletDto toDto(GateOfflineDevice device) {
        return GateTabletDto.builder()
                .deviceId(device.getDeviceId())
                .gateName(device.isGateAssigned() ? device.getGateName() : null)
                .status(device.getStatus())
                .lastSeenAt(device.getLastSeenAt())
                .build();
    }
}
