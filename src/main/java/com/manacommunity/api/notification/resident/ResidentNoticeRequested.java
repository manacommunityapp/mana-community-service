package com.manacommunity.api.notification.resident;

/** Asks for a message to a resident once the change that caused it has been committed. */
public record ResidentNoticeRequested(
        Long userId,
        Long communityId,
        String title,
        String body,
        String actionUrl) {
}
