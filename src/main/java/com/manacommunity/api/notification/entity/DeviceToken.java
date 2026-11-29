package com.manacommunity.api.notification.entity;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "device_token")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class DeviceToken {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long userId;
    @Column(nullable = false, length = 500) private String token;
    @Column(length = 10) @Builder.Default private String platform = "ANDROID";
    @Builder.Default private Boolean isActive = true;
    @Builder.Default private LocalDateTime registeredAt = LocalDateTime.now();
    private LocalDateTime lastSeenAt;
}
