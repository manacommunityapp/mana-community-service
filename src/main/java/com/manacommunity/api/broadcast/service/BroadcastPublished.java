package com.manacommunity.api.broadcast.service;

/** A broadcast that is due now; delivery happens once it is committed as sent. */
public record BroadcastPublished(Long broadcastId, Long communityId, Long senderId,
                                 String target, String title, String message) {
}
