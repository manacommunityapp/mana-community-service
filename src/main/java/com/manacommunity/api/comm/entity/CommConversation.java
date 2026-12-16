package com.manacommunity.api.comm.entity;

import com.manacommunity.api.comm.enums.CommConversationScope;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.util.UuidV7Generator;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "comm_conversation")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommConversation {

    @Id
    private UUID id;

    @Column(name = "legacy_id", unique = true)
    private Long legacyId;

    @Column(name = "community_id")
    private Long communityId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    @Builder.Default
    private CommConversationScope scope = CommConversationScope.SINGLE_COMMUNITY;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @Builder.Default
    private CommConversationType type = CommConversationType.DIRECT;

    @Column(length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "avatar_media_id")
    private Long avatarMediaId;

    @Column(name = "context_type", length = 48)
    private String contextType;

    @Column(name = "context_id", length = 120)
    private String contextId;

    @Column(name = "broadcast_only", nullable = false)
    @Builder.Default
    private Boolean broadcastOnly = false;

    @Column(name = "is_encrypted", nullable = false)
    @Builder.Default
    private Boolean isEncrypted = false;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "approval_status", nullable = false, length = 20)
    @Builder.Default
    private String approvalStatus = "APPROVED";

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "requires_approval", nullable = false)
    @Builder.Default
    private Boolean requiresApproval = false;

    @Column(name = "visibility", nullable = false, length = 24)
    @Builder.Default
    private String visibility = "COMMUNITY_PUBLIC";

    @Column(name = "category", length = 48)
    private String category;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "last_message_id")
    private UUID lastMessageId;

    @Column(name = "last_message_seq", nullable = false)
    @Builder.Default
    private Long lastMessageSeq = 0L;

    @Column(name = "last_message_preview", columnDefinition = "TEXT")
    private String lastMessagePreview;

    @Column(name = "last_message_at")
    private LocalDateTime lastMessageAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) id = UuidV7Generator.next();
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
