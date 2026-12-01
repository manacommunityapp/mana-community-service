package com.manacommunity.api.notification.entity;
import com.manacommunity.api.notification.enums.NotificationCategory;
import com.manacommunity.api.notification.enums.NotificationChannel;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalTime;
@Entity
@Table(name = "notification_preference",
    uniqueConstraints = @UniqueConstraint(name = "uk_pref_user_channel_category",
        columnNames = {"user_id", "channel", "category"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class NotificationPreference {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long userId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private NotificationChannel channel;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private NotificationCategory category;
    @Builder.Default private Boolean enabled = true;
    private LocalTime quietHoursStart;
    private LocalTime quietHoursEnd;
    @Builder.Default private Boolean dndEnabled = false;
}
