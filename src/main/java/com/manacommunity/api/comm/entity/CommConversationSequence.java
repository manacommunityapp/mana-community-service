package com.manacommunity.api.comm.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "comm_conversation_sequence")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommConversationSequence {

    @Id
    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(name = "next_seq", nullable = false)
    @Builder.Default
    private Long nextSeq = 0L;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = LocalDateTime.now();
    }
}
