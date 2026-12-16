package com.manacommunity.api.comm.entity;

import com.manacommunity.api.comm.util.UuidV7Generator;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
    name = "comm_announcement_ack",
    uniqueConstraints = @UniqueConstraint(name = "uq_comm_ann_ack", columnNames = {"conversation_id", "user_id"})
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommAnnouncementAck {

    @Id
    private UUID id;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "acknowledged_at", nullable = false, updatable = false)
    private LocalDateTime acknowledgedAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) id = UuidV7Generator.next();
        if (acknowledgedAt == null) acknowledgedAt = LocalDateTime.now();
    }
}
