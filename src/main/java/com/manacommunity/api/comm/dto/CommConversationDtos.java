package com.manacommunity.api.comm.dto;

import com.manacommunity.api.comm.enums.CommConversationScope;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.enums.CommMemberRole;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class CommConversationDtos {
    private CommConversationDtos() {}

    public record CreateConversationRequest(
            CommConversationType type,
            CommConversationScope scope,
            String title,
            String description,
            Long communityId,
            String contextType,
            String contextId,
            Boolean broadcastOnly,
            Boolean isEncrypted,
            List<Long> memberUserIds
    ) {}

    public record UpdateConversationRequest(
            String title,
            String description,
            Long avatarMediaId,
            Boolean broadcastOnly
    ) {}

    public record UpdateMemberSettingsRequest(
            Boolean isMuted,
            LocalDateTime mutedUntil,
            Boolean isArchived,
            Boolean isPinned
    ) {}

    public record ManageMembersRequest(
            List<Long> userIds,
            CommMemberRole role
    ) {}

    public record CreateInviteRequest(
            Long invitedUserId,
            Integer maxUses,
            Integer expiresInHours
    ) {}

    public record MemberView(
            Long userId,
            String fullName,
            String role,
            String flatNo,
            boolean isOnline,
            LocalDateTime lastSeenAt,
            long lastDeliveredSeq,
            long lastReadSeq,
            LocalDateTime joinedAt
    ) {}

    public record ConversationView(
            UUID id,
            Long legacyId,
            Long communityId,
            CommConversationScope scope,
            CommConversationType type,
            String title,
            String description,
            Long avatarMediaId,
            String contextType,
            String contextId,
            boolean broadcastOnly,
            boolean isEncrypted,
            boolean isGroup,
            boolean isMuted,
            LocalDateTime mutedUntil,
            boolean isArchived,
            boolean isPinned,
            String myRole,
            long lastMessageSeq,
            String lastMessagePreview,
            LocalDateTime lastMessageAt,
            long unreadCount,
            int memberCount,
            MemberView directPeer,
            List<MemberView> members,
            LocalDateTime createdAt
    ) {}

    public record GroupInviteView(
            UUID id,
            UUID conversationId,
            String inviteCode,
            String status,
            Integer maxUses,
            int useCount,
            LocalDateTime expiresAt,
            LocalDateTime createdAt
    ) {}
}
