package com.manacommunity.api.comm.dto;

import com.manacommunity.api.comm.enums.CommMessageType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CommMessageDtos {
    private CommMessageDtos() {}

    public record AttachmentInput(
            Long mediaObjectId,
            String storageKey,
            String thumbnailKey,
            String compressedKey,
            String fileName,
            String mimeType,
            Long sizeBytes,
            Integer durationMs,
            Integer width,
            Integer height,
            String waveformJson
    ) {}

    public record SendMessageRequest(
            UUID clientMessageId,
            CommMessageType messageType,
            String content,
            Map<String, Object> metadata,
            UUID replyToMessageId,
            List<AttachmentInput> attachments
    ) {}

    public record EditMessageRequest(String content) {}

    public record ForwardMessageRequest(List<UUID> targetConversationIds) {}

    public record ReactionRequest(String emoji) {}

    public record PollVoteRequest(String optionId) {}

    public record ReadReceiptRequest(Long lastReadSeq, List<UUID> messageIds) {}

    public record AttachmentView(
            UUID id,
            Long mediaObjectId,
            String storageKey,
            String url,
            String thumbnailUrl,
            String fileName,
            String mimeType,
            long sizeBytes,
            Integer durationMs,
            Integer width,
            Integer height,
            String waveformJson,
            String scanStatus
    ) {}

    public record ReactionSummary(
            String emoji,
            long count,
            boolean reactedByMe,
            List<Long> userIds
    ) {}

    public record MentionView(
            Long mentionedUserId,
            String mentionType,
            Integer offsetStart,
            Integer offsetLength
    ) {}

    public record EditHistoryView(
            UUID id,
            String previousContent,
            Long editedBy,
            LocalDateTime editedAt
    ) {}

    public record MessageView(
            UUID id,
            UUID conversationId,
            long seqNo,
            Long senderId,
            String senderName,
            UUID clientMessageId,
            CommMessageType messageType,
            String content,
            Map<String, Object> metadata,
            UUID replyToMessageId,
            MessagePreviewView replyToPreview,
            UUID forwardedFromMessageId,
            boolean isEdited,
            boolean isDeleted,
            boolean isPinned,
            boolean isStarredByMe,
            List<AttachmentView> attachments,
            List<ReactionSummary> reactions,
            List<MentionView> mentions,
            int deliveredCount,
            int readCount,
            LocalDateTime createdAt,
            LocalDateTime editedAt
    ) {}

    public record MessagePreviewView(
            UUID id,
            Long senderId,
            String senderName,
            CommMessageType messageType,
            String contentPreview
    ) {}

    public record MessagePageView(
            List<MessageView> messages,
            Long nextBeforeSeq,
            Long latestSeq,
            boolean hasMore
    ) {}
}
