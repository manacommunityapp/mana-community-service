package com.manacommunity.api.notification.entity;
import com.manacommunity.api.notification.enums.NotificationChannel;
import jakarta.persistence.*;
import lombok.*;
@Entity
@Table(name = "notification_template",
    uniqueConstraints = @UniqueConstraint(name = "uk_template_code_channel_lang",
        columnNames = {"template_code", "channel", "language_code"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class NotificationTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 100) private String templateCode;
    @Column(nullable = false, length = 60) private String module;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private NotificationChannel channel;
    @Column(nullable = false, length = 500) private String titleTemplate;
    @Column(nullable = false, columnDefinition = "TEXT") private String bodyTemplate;
    @Column(nullable = false, length = 10) @Builder.Default private String languageCode = "en";
    private String dltTemplateId;
    @Builder.Default private Boolean isActive = true;
}
