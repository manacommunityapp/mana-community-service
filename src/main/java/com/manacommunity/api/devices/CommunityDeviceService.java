package com.manacommunity.api.devices;

import com.manacommunity.api.devices.CommunityDeviceDtos.*;
import com.manacommunity.api.events.dto.EventResponse;
import com.manacommunity.api.events.service.EventService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.noticeboard.entity.Notice;
import com.manacommunity.api.noticeboard.repository.NoticeRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Clubhouse counters and lobby displays: registration, admin approval, and the signed-out
 * lobby feed. Gate tablets have their own, offline-capable path in {@code sync}.
 */
@Service
@RequiredArgsConstructor
public class CommunityDeviceService {

    static final Set<String> KINDS = Set.of(CommunityDevice.CLUBHOUSE_COUNTER, CommunityDevice.LOBBY_DISPLAY);
    private static final Pattern DEVICE_ID = Pattern.compile("[A-Za-z0-9_-]{8,100}");
    private static final int MAX_NOTICES = 10;
    private static final int MAX_EVENTS = 8;
    private static final int MAX_BODY = 400;
    /** Don't write last-seen on every poll. */
    private static final long SEEN_WRITE_SECONDS = 60;

    private final CommunityDeviceRepository repository;
    private final NoticeRepository noticeRepository;
    private final EventService eventService;
    private final SecureRandom random = new SecureRandom();
    private Clock clock = Clock.systemDefaultZone();

    void setClock(Clock clock) {
        this.clock = clock;
    }

    // ── Registration (signed-in staff on the tablet) ──────────────────────────

    /**
     * Registers this tablet, or re-registers it with a new secret. A new secret always needs
     * approval again, so someone who learns a device id cannot take over an approved display.
     */
    @Transactional
    public RegisterDeviceResponse register(AppUser user, RegisterDeviceRequest request) {
        Community community = user.getCommunity();
        if (community == null) throw new InvalidInputException("Your account is not linked to a society");
        String kind = normaliseKind(request.kind());
        String deviceId = request.deviceId() == null ? "" : request.deviceId().trim();
        if (!DEVICE_ID.matcher(deviceId).matches()) throw new InvalidInputException("Invalid device id");
        String label = cleanLabel(request.label(), defaultLabel(kind));

        String secret = newSecret();
        CommunityDevice device = repository.findByCommunityIdAndDeviceId(community.getId(), deviceId)
                .orElseGet(() -> CommunityDevice.builder().community(community).deviceId(deviceId).build());
        if (CommunityDevice.BLOCKED.equals(device.getStatus())) {
            throw new UnauthorizedActionException("This tablet is blocked. Ask an admin to unblock it.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        device.setKind(kind);
        device.setLabel(label);
        device.setSecretHash(hash(secret));
        device.setStatus(CommunityDevice.PENDING);
        device.setStatusChangedAt(now);
        device.setStatusChangedBy(user.getId());
        device.setRegisteredBy(user.getId());
        device.setLastSeenAt(now);
        return new RegisterDeviceResponse(toDto(repository.save(device)), secret);
    }

    // ── The device itself (signed out) ────────────────────────────────────────

    @Transactional
    public DeviceStatusDto status(String deviceId, String secret) {
        CommunityDevice device = authenticate(deviceId, secret);
        touch(device);
        return new DeviceStatusDto(device.getKind(), device.getLabel(), device.getStatus(), communityName(device));
    }

    /** Society-wide notices and upcoming events. Nothing personal, nothing for one tower or group. */
    @Transactional
    public DisplayFeedDto displayFeed(String deviceId, String secret) {
        CommunityDevice device = authenticate(deviceId, secret);
        touch(device);
        LocalDateTime now = LocalDateTime.now(clock);
        if (!CommunityDevice.LOBBY_DISPLAY.equals(device.getKind()) || !device.isActive()) {
            return new DisplayFeedDto(device.getStatus(), device.getLabel(), communityName(device), List.of(), List.of(), now);
        }
        Long communityId = device.getCommunity().getId();
        List<DisplayNotice> notices = noticeRepository.findActiveByCommunity(communityId, LocalDate.now(clock)).stream()
                .filter(n -> n.getStatus() == Notice.NoticeStatus.PUBLISHED)
                .filter(n -> n.getTargetAudience() == Notice.TargetAudience.ALL)
                .filter(n -> n.getScheduledPublishAt() == null || !n.getScheduledPublishAt().isAfter(now))
                .limit(MAX_NOTICES)
                .map(n -> new DisplayNotice(n.getId(), n.getTitle(), excerpt(n.getBody()),
                        n.getCategory() != null ? n.getCategory().name() : null,
                        n.getPriority() != null ? n.getPriority().name() : null,
                        n.isPinned(), n.getCreatedAt()))
                .toList();
        List<DisplayEvent> events = eventService.getUpcomingEvents(communityId, null, null).stream()
                .limit(MAX_EVENTS)
                .map(this::toDisplayEvent)
                .toList();
        return new DisplayFeedDto(device.getStatus(), device.getLabel(), communityName(device), notices, events, now);
    }

    // ── Admin ─────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<DeviceDto> list(Long communityId) {
        return repository.findByCommunityIdOrderByCreatedAtDesc(communityId).stream().map(this::toDto).toList();
    }

    @Transactional
    public DeviceDto approve(Long communityId, Long id, Long adminId) {
        CommunityDevice device = find(communityId, id);
        if (CommunityDevice.BLOCKED.equals(device.getStatus())) {
            throw new InvalidInputException("Unblock the tablet before approving it");
        }
        return setStatus(device, CommunityDevice.ACTIVE, adminId);
    }

    /** Unblocking returns the tablet to approved; it keeps the secret it already has. */
    @Transactional
    public DeviceDto setBlocked(Long communityId, Long id, boolean blocked, Long adminId) {
        return setStatus(find(communityId, id), blocked ? CommunityDevice.BLOCKED : CommunityDevice.ACTIVE, adminId);
    }

    @Transactional
    public DeviceDto rename(Long communityId, Long id, String label) {
        CommunityDevice device = find(communityId, id);
        device.setLabel(cleanLabel(label, device.getLabel()));
        return toDto(repository.save(device));
    }

    @Transactional
    public void remove(Long communityId, Long id) {
        repository.delete(find(communityId, id));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private CommunityDevice authenticate(String deviceId, String secret) {
        if (deviceId == null || secret == null || deviceId.isBlank() || secret.isBlank()) {
            throw new UnauthorizedActionException("Device credentials are required");
        }
        byte[] presented = hash(secret.trim()).getBytes(StandardCharsets.US_ASCII);
        Optional<CommunityDevice> match = repository.findByDeviceId(deviceId.trim()).stream()
                .filter(d -> MessageDigest.isEqual(d.getSecretHash().getBytes(StandardCharsets.US_ASCII), presented))
                .findFirst();
        return match.orElseThrow(() -> new UnauthorizedActionException("Unknown device. Set this tablet up again."));
    }

    private void touch(CommunityDevice device) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (device.getLastSeenAt() == null || device.getLastSeenAt().plusSeconds(SEEN_WRITE_SECONDS).isBefore(now)) {
            device.setLastSeenAt(now);
            repository.save(device);
        }
    }

    private CommunityDevice find(Long communityId, Long id) {
        return repository.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Device", id));
    }

    private DeviceDto setStatus(CommunityDevice device, String status, Long adminId) {
        device.setStatus(status);
        device.setStatusChangedAt(LocalDateTime.now(clock));
        device.setStatusChangedBy(adminId);
        return toDto(repository.save(device));
    }

    static String normaliseKind(String kind) {
        String k = kind == null ? "" : kind.trim().toUpperCase(java.util.Locale.ROOT);
        if (!KINDS.contains(k)) throw new InvalidInputException("Unknown device kind: " + kind);
        return k;
    }

    private static String defaultLabel(String kind) {
        return CommunityDevice.LOBBY_DISPLAY.equals(kind) ? "Lobby display" : "Clubhouse counter";
    }

    private static String cleanLabel(String label, String fallback) {
        String l = label == null ? "" : label.trim().replaceAll("\\s+", " ");
        if (l.isEmpty()) return fallback;
        return l.length() > 100 ? l.substring(0, 100) : l;
    }

    private static String excerpt(String body) {
        if (body == null) return null;
        String b = body.trim();
        return b.length() > MAX_BODY ? b.substring(0, MAX_BODY - 1) + "…" : b;
    }

    private DisplayEvent toDisplayEvent(EventResponse e) {
        String venue = e.getVenue() != null && !e.getVenue().isBlank() ? e.getVenue() : e.getLocation();
        return new DisplayEvent(e.getId(), e.getTitle(), e.getStartDate(), e.getStartTime(), venue);
    }

    private static String communityName(CommunityDevice device) {
        return device.getCommunity() != null ? device.getCommunity().getName() : null;
    }

    private String newSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private DeviceDto toDto(CommunityDevice d) {
        return new DeviceDto(d.getId(), d.getDeviceId(), d.getKind(), d.getLabel(), d.getStatus(), d.getCreatedAt(), d.getLastSeenAt());
    }
}
