package com.manacommunity.api.comm.entity;

import com.manacommunity.api.comm.util.UuidV7Generator;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "comm_message_edit_history")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommMessageEditHistory {

    @Id
    private UUID id;

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "previous_content", columnDefinition = "TEXT")
    private String previousContent;

    @Column(name = "edited_by", nullable = false)
    private Long editedBy;

    @Column(name = "edited_at", nullable = false)
    private LocalDateTime editedAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) id = UuidV7Generator.next();
        if (editedAt == null) editedAt = LocalDateTime.now();
    }
}
