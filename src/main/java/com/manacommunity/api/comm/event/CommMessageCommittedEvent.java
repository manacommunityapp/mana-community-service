package com.manacommunity.api.comm.event;

import com.manacommunity.api.comm.enums.CommMessageType;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.List;
import java.util.UUID;

/**
 * Domain event published strictly after database commit whenever a message is persisted
 * in the unified communication platform. Consumed by push/notification workers and
 * cross-module integrations.
 */
@Getter
public class CommMessageCommittedEvent extends ApplicationEvent {

    private final UUID messageId;
    private final UUID conversationId;
    private final Long communityId;
    private final Long senderId;
    private final String senderName;
    private final CommMessageType messageType;
    private final String contentPreview;
    private final boolean broadcastOnly;
    private final List<Long> recipientIds;
    private final List<Long> mentionedUserIds;

    public CommMessageCommittedEvent(
            Object source,
            UUID messageId,
            UUID conversationId,
            Long communityId,
            Long senderId,
            String senderName,
            CommMessageType messageType,
            String rawContent,
            boolean broadcastOnly,
            List<Long> recipientIds,
            List<Long> mentionedUserIds) {
        super(source);
        this.messageId = messageId;
        this.conversationId = conversationId;
        this.communityId = communityId;
        this.senderId = senderId;
        this.senderName = senderName;
        this.messageType = messageType != null ? messageType : CommMessageType.TEXT;
        this.contentPreview = rawContent != null && rawContent.length() > 90
                ? rawContent.substring(0, 87) + "..."
                : (rawContent != null ? rawContent : "");
        this.broadcastOnly = broadcastOnly;
        this.recipientIds = recipientIds != null ? List.copyOf(recipientIds) : List.of();
        this.mentionedUserIds = mentionedUserIds != null ? List.copyOf(mentionedUserIds) : List.of();
    }
}
