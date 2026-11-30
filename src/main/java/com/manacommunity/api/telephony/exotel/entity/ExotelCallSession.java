package com.manacommunity.api.telephony.exotel.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "exotel_call_session")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ExotelCallSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "call_sid", nullable = false, unique = true, length = 128)
    private String callSid;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "flat_id")
    private Long flatId;

    @Column(name = "from_number", nullable = false, length = 32)
    private String fromNumber;

    @Column(name = "to_number", nullable = false, length = 32)
    private String toNumber;

    @Column(name = "virtual_number", length = 32)
    private String virtualNumber;

    @Builder.Default
    @Column(nullable = false, length = 24)
    private String direction = "OUTBOUND_BRIDGE";

    @Builder.Default
    @Column(nullable = false, length = 32)
    private String status = "INITIATED";

    @Builder.Default
    @Column(name = "duration_seconds", nullable = false)
    private Integer durationSeconds = 0;

    @Column(name = "recording_url", length = 512)
    private String recordingUrl;

    @Builder.Default
    @Column(nullable = false, length = 32)
    private String provider = "EXOTEL";

    @Builder.Default
    @Column(name = "routing_mode", nullable = false, length = 32)
    private String routingMode = "IVR_PRIMARY";

    @Column(name = "raw_payload", columnDefinition = "TEXT")
    private String rawPayload;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
