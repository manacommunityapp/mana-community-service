package com.manacommunity.api.comm.entity;

import com.manacommunity.api.comm.enums.CommMessageType;
import com.manacommunity.api.comm.util.UuidV7Generator;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "comm_message")
@IdClass(CommMessageId.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommMessage {

    @Id
    private UUID id;

    @Id
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "seq_no", nullable = false)
    private Long seqNo;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Column(name = "client_message_id")
    private UUID clientMessageId;

    @Enumerated(EnumType.STRING)
    @Column(name = "message_type", nullable = false, length = 24)
    @Builder.Default
    private CommMessageType messageType = CommMessageType.TEXT;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;

    @Column(name = "reply_to_message_id")
    private UUID replyToMessageId;

    @Column(name = "forwarded_from_message_id")
    private UUID forwardedFromMessageId;

    @Column(name = "is_edited", nullable = false)
    @Builder.Default
    private Boolean isEdited = false;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private Boolean isDeleted = false;

    @Column(name = "deleted_scope", length = 16)
    private String deletedScope;

    @Column(name = "deleted_by")
    private Long deletedBy;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Column(name = "is_pinned", nullable = false)
    @Builder.Default
    private Boolean isPinned = false;

    @Column(name = "pinned_by")
    private Long pinnedBy;

    @Column(name = "pinned_at")
    private LocalDateTime pinnedAt;

    @Column(name = "edited_at")
    private LocalDateTime editedAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) id = UuidV7Generator.next();
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
