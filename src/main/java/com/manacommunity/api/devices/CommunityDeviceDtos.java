package com.manacommunity.api.devices;

import java.time.LocalDateTime;
import java.util.List;

public final class CommunityDeviceDtos {

    private CommunityDeviceDtos() {}

    public record RegisterDeviceRequest(String deviceId, String kind, String label) {}

    /** {@code deviceSecret} is returned once, at registration; the server keeps only its hash. */
    public record RegisterDeviceResponse(DeviceDto device, String deviceSecret) {}

    public record DeviceDto(
            Long id,
            String deviceId,
            String kind,
            String label,
            String status,
            LocalDateTime createdAt,
            LocalDateTime lastSeenAt
    ) {}

    /** What a signed-out device learns about itself. */
    public record DeviceStatusDto(String kind, String label, String status, String communityName) {}

    public record LabelRequest(String label) {}

    public record BlockRequest(boolean blocked) {}

    public record DisplayNotice(
            Long id,
            String title,
            String body,
            String category,
            String priority,
            boolean pinned,
            LocalDateTime postedAt
    ) {}

    public record DisplayEvent(Long id, String title, String startDate, String startTime, String venue) {}

    /** The lobby display's content. Empty lists unless the display is approved. */
    public record DisplayFeedDto(
            String status,
            String label,
            String communityName,
            List<DisplayNotice> notices,
            List<DisplayEvent> events,
            LocalDateTime generatedAt
    ) {}
}
