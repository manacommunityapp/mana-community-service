package com.manacommunity.api.comm.dto;

import com.manacommunity.api.comm.enums.CommWsEventType;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class CommWsDtos {
    private CommWsDtos() {}

    public record CommWsCommand(
            CommWsEventType eventType,
            UUID conversationId,
            UUID messageId,
            UUID clientMessageId,
            Long afterSeq,
            String deviceId,
            CommMessageDtos.SendMessageRequest message,
            String content,
            String emoji,
            String deleteScope
    ) {}

    public record CommWsEnvelope(
            CommWsEventType eventType,
            UUID eventId,
            UUID conversationId,
            UUID messageId,
            UUID clientMessageId,
            Long seqNo,
            Long actorUserId,
            Instant timestamp,
            Object payload
    ) {}

    public record DeviceHeartbeatPayload(
            String deviceId,
            UUID viewingConversationId
    ) {}

    public record MessageAckPayload(
            UUID clientMessageId,
            UUID messageId,
            UUID conversationId,
            long seqNo,
            boolean deduplicated
    ) {}

    public record PresenceEventPayload(
            Long userId,
            boolean online,
            String lastSeenAt
    ) {}

    public record SyncCompletePayload(
            UUID conversationId,
            long fromSeq,
            long latestSeq,
            int count,
            Object messages
    ) {}

    public record TypingPayload(
            UUID conversationId,
            Long userId,
            String fullName,
            boolean typing
    ) {}

    public record ReactionEventPayload(
            UUID conversationId,
            UUID messageId,
            Long userId,
            String emoji,
            boolean added
    ) {}

    public record DeleteEventPayload(
            UUID conversationId,
            UUID messageId,
            Long deletedBy,
            String scope
    ) {}

    public record ReceiptEventPayload(
            UUID conversationId,
            UUID messageId,
            Long userId,
            long upToSeq,
            Map<String, Object> extra
    ) {}
}
