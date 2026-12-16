package com.manacommunity.api.dto.chat;

import java.util.List;

/**
 * Request body for POST /api/chat/conversations/group.
 * Accepts both {title, participantUserIds} and {groupName, memberUserIds}.
 */
public record CreateGroupRequest(
        String title,
        String groupName,
        List<Long> participantUserIds,
        List<Long> memberUserIds
) {
    public CreateGroupRequest(String title, List<Long> participantUserIds) {
        this(title, null, participantUserIds, null);
    }

    public String resolvedTitle() {
        if (title != null && !title.isBlank()) {
            return title;
        }
        return groupName;
    }

    public List<Long> resolvedMemberUserIds() {
        return participantUserIds != null ? participantUserIds : memberUserIds;
    }
}
