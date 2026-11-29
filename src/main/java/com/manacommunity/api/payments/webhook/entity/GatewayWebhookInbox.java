package com.manacommunity.api.payments.webhook.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Entity
@Table(name = "gateway_webhook_inbox",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_webhook_inbox_event",
                columnNames = {"gateway", "account_id", "event_id"}))
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class GatewayWebhookInbox {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String gateway;

    @Column(name = "account_id", nullable = false, length = 50)
    private String accountId;

    @Column(name = "event_id", nullable = false, length = 100)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 80)
    private String eventType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(nullable = false, length = 20) @Builder.Default
    private String status = "RECEIVED";

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "retry_count", nullable = false) @Builder.Default
    private Integer retryCount = 0;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @PrePersist protected void onCreate() {
        if (receivedAt == null) receivedAt = LocalDateTime.now();
    }
}
