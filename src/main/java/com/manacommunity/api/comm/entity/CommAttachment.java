package com.manacommunity.api.comm.entity;

import com.manacommunity.api.comm.util.UuidV7Generator;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "comm_attachment")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommAttachment {

    @Id
    private UUID id;

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "message_created_at", nullable = false)
    private LocalDateTime messageCreatedAt;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "media_object_id")
    private Long mediaObjectId;

    @Column(name = "storage_key", nullable = false, length = 500)
    private String storageKey;

    @Column(name = "thumbnail_key", length = 500)
    private String thumbnailKey;

    @Column(name = "compressed_key", length = 500)
    private String compressedKey;

    @Column(name = "file_name", length = 255)
    private String fileName;

    @Column(name = "mime_type", nullable = false, length = 120)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    @Builder.Default
    private Long sizeBytes = 0L;

    @Column(name = "duration_ms")
    private Integer durationMs;

    private Integer width;
    private Integer height;

    @Column(name = "waveform_json", columnDefinition = "TEXT")
    private String waveformJson;

    @Column(name = "scan_status", nullable = false, length = 24)
    @Builder.Default
    private String scanStatus = "CLEAN";

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) id = UuidV7Generator.next();
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
