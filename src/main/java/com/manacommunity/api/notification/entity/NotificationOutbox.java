package com.manacommunity.api.notification.entity;
import com.manacommunity.api.notification.enums.*;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "notification_outbox")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class NotificationOutbox {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long recipientId;
    @Column(nullable = false, length = 100) private String templateCode;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private NotificationChannel channel;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private NotificationPriority priority;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private NotificationCategory category;
    @Column(columnDefinition = "TEXT") private String templateData;
    @Column(length = 100) private String deduplicationKey;
    @Column(length = 64) private String contentHash;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    @Builder.Default private DeliveryStatus status = DeliveryStatus.QUEUED;
    @Builder.Default private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime processedAt;
    @Builder.Default private int attemptCount = 0;
    private LocalDateTime nextAttemptAt;
    private Long communityId;
}
