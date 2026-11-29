package com.manacommunity.api.notification.entity;
import com.manacommunity.api.notification.enums.NotificationCategory;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "in_app_notification")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class InAppNotification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long recipientId;
    @Column(nullable = false, length = 500) private String title;
    @Column(columnDefinition = "TEXT") private String body;
    @Enumerated(EnumType.STRING) @Column(length = 20) private NotificationCategory category;
    @Column(length = 500) private String deepLink;
    @Column(length = 100) private String deduplicationKey;
    @Builder.Default private Boolean isRead = false;
    @Builder.Default private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime readAt;
    private Long outboxId;
}
