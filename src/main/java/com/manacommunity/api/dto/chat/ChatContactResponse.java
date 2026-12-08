package com.manacommunity.api.dto.chat;

import java.time.Instant;

/**
 * A user the caller can chat with (other party in a DIRECT thread, or a
 * pickable member in the "start new chat" list).
 */
public record ChatContactResponse(
        Long id,
        String name,
        String role,
        String avatarInitials,
        boolean isOnline,
        boolean isVerified,
        Instant lastSeenAt
) {
    public ChatContactResponse(
            Long id,
            String name,
            String role,
            String avatarInitials,
            boolean isOnline,
            boolean isVerified) {
        this(id, name, role, avatarInitials, isOnline, isVerified, null);
    }
}
