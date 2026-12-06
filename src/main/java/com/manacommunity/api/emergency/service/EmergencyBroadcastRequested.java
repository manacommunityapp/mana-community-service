package com.manacommunity.api.emergency.service;

import java.util.List;

/** An emergency message to everyone in a society. */
public record EmergencyBroadcastRequested(Long communityId, Long senderId, String message, String severity,
                                          boolean alsoBySms, List<Long> recipientIds) {
}
