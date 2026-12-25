package com.manacommunity.api.security.camera;

import lombok.Builder;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Builder
public class SnapshotResponse {
    private Long cameraId;
    private String cameraName;
    private String snapshotUrl;
    private LocalDateTime capturedAt;
    private LocalDateTime takenAt;
}
