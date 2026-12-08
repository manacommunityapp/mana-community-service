package com.manacommunity.api.dto.chat;

import java.time.Instant;

/**
 * Real-time presence state for a chat user.
 * {@code isOnline} is backed by a 30-second TTL key in Redis; when expired or
 * disconnected, {@code lastSeenAt} reports the last recorded heartbeat time.
 */
public record ChatPresenceResponse(
        Long userId,
        boolean isOnline,
        Instant lastSeenAt
) {}
