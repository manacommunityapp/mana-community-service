package com.manacommunity.api.comm.entity;

import com.manacommunity.api.comm.util.UuidV7Generator;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "comm_message_mention")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommMessageMention {

    @Id
    private UUID id;

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "mentioned_user_id")
    private Long mentionedUserId;

    @Column(name = "mention_type", nullable = false, length = 16)
    @Builder.Default
    private String mentionType = "USER";

    @Column(name = "offset_start")
    private Integer offsetStart;

    @Column(name = "offset_length")
    private Integer offsetLength;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) id = UuidV7Generator.next();
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
