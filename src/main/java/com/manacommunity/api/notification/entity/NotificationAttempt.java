package com.manacommunity.api.notification.entity;
import com.manacommunity.api.notification.enums.DeliveryStatus;
import com.manacommunity.api.notification.enums.NotificationChannel;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "notification_attempt")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class NotificationAttempt {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long outboxId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private NotificationChannel channel;
    @Column(nullable = false) private int attemptNumber;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private DeliveryStatus status;
    @Column(length = 2000) private String providerResponse;
    @Builder.Default private LocalDateTime timestamp = LocalDateTime.now();
    private String providerMessageId;
}
