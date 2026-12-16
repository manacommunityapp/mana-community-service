package com.manacommunity.api.comm.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.dto.CommMessageDtos;
import com.manacommunity.api.comm.entity.*;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.repository.*;
import com.manacommunity.api.dto.chat.ChatPresenceResponse;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.media.service.MediaUrlService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Batch-loading DTO mapper for CommConversation and CommMessage views.
 * Eliminates N+1 queries and respects user privacy preferences (online/last seen).
 */
@Component
@RequiredArgsConstructor
public class CommViewAssembler {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final AppUserRepository userRepository;
    private final CommConversationMemberRepository memberRepository;
    private final CommMessageRepository messageRepository;
    private final CommAttachmentRepository attachmentRepository;
    private final CommMessageReactionRepository reactionRepository;
    private final CommMessageMentionRepository mentionRepository;
    private final CommMessageDeliveryReceiptRepository deliveryReceiptRepository;
    private final CommMessageReadReceiptRepository readReceiptRepository;
    private final CommStarredMessageRepository starredRepository;
    private final CommUserPreferenceRepository preferenceRepository;
    private final CommPollVoteRepository pollVoteRepository;
    private final CommRedisStateService redisStateService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private MediaRepository mediaObjectRepository;

    @Autowired(required = false)
    private MediaUrlService mediaUrlService;

    public CommConversationDtos.ConversationView toConversationView(
            CommConversation conv,
            CommConversationMember myMembership,
            Long viewerUserId) {
        return toConversationViews(List.of(conv), Map.of(conv.getId(), myMembership), viewerUserId).get(0);
    }

    public List<CommConversationDtos.ConversationView> toConversationViews(
            List<CommConversation> conversations,
            Map<UUID, CommConversationMember> myMembershipByConv,
            Long viewerUserId) {
        if (conversations == null || conversations.isEmpty()) return List.of();

        Map<UUID, List<CommConversationMember>> membersByConv = new HashMap<>();
        Set<Long> allUserIds = new LinkedHashSet<>();
        for (CommConversation conv : conversations) {
            List<CommConversationMember> members = memberRepository.findByConversationIdAndIsActiveTrue(conv.getId());
            membersByConv.put(conv.getId(), members);
            members.forEach(m -> allUserIds.add(m.getUserId()));
        }

        Map<Long, AppUser> usersById = userRepository.findAllById(allUserIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        Map<Long, CommUserPreference> prefsByUserId = preferenceRepository.findAllById(allUserIds).stream()
                .collect(Collectors.toMap(CommUserPreference::getUserId, Function.identity()));
        Map<Long, ChatPresenceResponse> presenceMap = redisStateService.getPresenceMap(allUserIds);

        List<CommConversationDtos.ConversationView> views = new ArrayList<>(conversations.size());
        for (CommConversation conv : conversations) {
            CommConversationMember me = myMembershipByConv.get(conv.getId());
            List<CommConversationMember> members = membersByConv.getOrDefault(conv.getId(), List.of());

            List<CommConversationDtos.MemberView> memberViews = members.stream()
                    .map(m -> toMemberView(m, usersById.get(m.getUserId()), prefsByUserId.get(m.getUserId()), presenceMap.get(m.getUserId())))
                    .toList();

            CommConversationDtos.MemberView directPeer = null;
            if (conv.getType() == CommConversationType.DIRECT) {
                directPeer = memberViews.stream()
                        .filter(m -> !Objects.equals(m.userId(), viewerUserId))
                        .findFirst()
                        .orElse(memberViews.isEmpty() ? null : memberViews.get(0));
            }

            long lastReadSeq = me != null && me.getLastReadSeq() != null ? me.getLastReadSeq() : 0L;
            long unreadCount = viewerUserId == null ? 0L : messageRepository.countUnreadAfterSeq(conv.getId(), lastReadSeq, viewerUserId);

            boolean isGroup = conv.getType() != CommConversationType.DIRECT && conv.getType() != CommConversationType.SAVED_NOTES;
            String displayTitle = conv.getTitle();
            if ((displayTitle == null || displayTitle.isBlank()) && directPeer != null) {
                displayTitle = directPeer.fullName();
            }

            views.add(new CommConversationDtos.ConversationView(
                    conv.getId(),
                    conv.getLegacyId(),
                    conv.getCommunityId(),
                    conv.getScope(),
                    conv.getType(),
                    displayTitle,
                    conv.getDescription(),
                    conv.getAvatarMediaId(),
                    conv.getContextType(),
                    conv.getContextId(),
                    Boolean.TRUE.equals(conv.getBroadcastOnly()),
                    Boolean.TRUE.equals(conv.getIsEncrypted()),
                    isGroup,
                    me != null && Boolean.TRUE.equals(me.getIsMuted()),
                    me != null ? me.getMutedUntil() : null,
                    me != null && Boolean.TRUE.equals(me.getIsArchived()),
                    me != null && Boolean.TRUE.equals(me.getIsPinned()),
                    me != null ? me.getRole().name() : null,
                    conv.getLastMessageSeq() != null ? conv.getLastMessageSeq() : 0L,
                    conv.getLastMessagePreview(),
                    conv.getLastMessageAt(),
                    unreadCount,
                    members.size(),
                    directPeer,
                    memberViews,
                    conv.getCreatedAt()
            ));
        }
        return views;
    }

    public CommMessageDtos.MessageView toMessageView(CommMessage message, Long viewerUserId) {
        List<CommMessageDtos.MessageView> views = toMessageViews(List.of(message), viewerUserId);
        return views.get(0);
    }

    public List<CommMessageDtos.MessageView> toMessageViews(List<CommMessage> messages, Long viewerUserId) {
        if (messages == null || messages.isEmpty()) return List.of();

        List<UUID> msgIds = messages.stream().map(CommMessage::getId).toList();
        Set<Long> senderIds = messages.stream().map(CommMessage::getSenderId).collect(Collectors.toSet());
        messages.stream().map(CommMessage::getReplyToMessageId).filter(Objects::nonNull).forEach(msgIdsForReply -> {});

        Map<Long, AppUser> sendersById = userRepository.findAllById(senderIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));

        Map<UUID, List<CommAttachment>> attachmentsByMsg = attachmentRepository.findByMessageIdIn(msgIds).stream()
                .collect(Collectors.groupingBy(CommAttachment::getMessageId));

        Map<UUID, List<CommMessageReaction>> reactionsByMsg = reactionRepository.findByMessageIdIn(msgIds).stream()
                .collect(Collectors.groupingBy(CommMessageReaction::getMessageId));

        Map<UUID, List<CommMessageDeliveryReceipt>> deliveryByMsg = deliveryReceiptRepository.findByMessageIdIn(msgIds).stream()
                .collect(Collectors.groupingBy(CommMessageDeliveryReceipt::getMessageId));

        Map<UUID, List<CommMessageReadReceipt>> readsByMsg = readReceiptRepository.findByMessageIdIn(msgIds).stream()
                .collect(Collectors.groupingBy(CommMessageReadReceipt::getMessageId));

        Set<UUID> starredSet = viewerUserId == null ? Set.of()
                : starredRepository.findByUserIdAndMessageIdIn(viewerUserId, msgIds).stream()
                .map(CommStarredMessage::getMessageId)
                .collect(Collectors.toSet());

        Map<UUID, CommMessage> existingById = messages.stream()
                .collect(Collectors.toMap(CommMessage::getId, Function.identity(), (a, b) -> a));

        List<CommMessageDtos.MessageView> result = new ArrayList<>(messages.size());
        for (CommMessage m : messages) {
            AppUser sender = sendersById.get(m.getSenderId());
            String senderName = sender != null ? sender.getFullName() : ("User #" + m.getSenderId());

            Map<String, Object> metadata = parseMetadata(m.getMetadataJson());
            if ("POLL".equals(m.getMessageType().name())) {
                enrichPollVotes(m.getId(), metadata, viewerUserId);
            }

            CommMessageDtos.MessagePreviewView replyPreview = buildReplyPreview(m.getReplyToMessageId(), existingById, sendersById);

            List<CommMessageDtos.AttachmentView> attachmentViews = attachmentsByMsg.getOrDefault(m.getId(), List.of()).stream()
                    .map(this::toAttachmentView)
                    .toList();

            List<CommMessageDtos.ReactionSummary> reactionSummaries = summarizeReactions(
                    reactionsByMsg.getOrDefault(m.getId(), List.of()), viewerUserId);

            List<CommMessageDtos.MentionView> mentionViews = mentionRepository.findByMessageId(m.getId()).stream()
                    .map(mt -> new CommMessageDtos.MentionView(mt.getMentionedUserId(), mt.getMentionType(), mt.getOffsetStart(), mt.getOffsetLength()))
                    .toList();

            String displayContent = Boolean.TRUE.equals(m.getIsDeleted())
                    ? "This message was deleted"
                    : m.getContent();

            result.add(new CommMessageDtos.MessageView(
                    m.getId(),
                    m.getConversationId(),
                    m.getSeqNo(),
                    m.getSenderId(),
                    senderName,
                    m.getClientMessageId(),
                    m.getMessageType(),
                    displayContent,
                    metadata,
                    m.getReplyToMessageId(),
                    replyPreview,
                    m.getForwardedFromMessageId(),
                    Boolean.TRUE.equals(m.getIsEdited()),
                    Boolean.TRUE.equals(m.getIsDeleted()),
                    Boolean.TRUE.equals(m.getIsPinned()),
                    starredSet.contains(m.getId()),
                    Boolean.TRUE.equals(m.getIsDeleted()) ? List.of() : attachmentViews,
                    reactionSummaries,
                    mentionViews,
                    deliveryByMsg.getOrDefault(m.getId(), List.of()).size(),
                    readsByMsg.getOrDefault(m.getId(), List.of()).size(),
                    m.getCreatedAt(),
                    m.getEditedAt()
            ));
        }
        return result;
    }

    public CommMessageDtos.AttachmentView toAttachmentView(CommAttachment a) {
        String url = resolveMediaUrl(a.getMediaObjectId(), a.getStorageKey(), false);
        String thumbUrl = resolveMediaUrl(a.getMediaObjectId(), a.getThumbnailKey(), true);
        if ((url == null || url.isBlank()) && a.getStorageKey() != null) {
            url = "/api/comm/attachments/" + a.getId() + "/download";
        }
        return new CommMessageDtos.AttachmentView(
                a.getId(),
                a.getMediaObjectId(),
                a.getStorageKey(),
                url,
                thumbUrl,
                a.getFileName(),
                a.getMimeType(),
                a.getSizeBytes() != null ? a.getSizeBytes() : 0L,
                a.getDurationMs(),
                a.getWidth(),
                a.getHeight(),
                a.getWaveformJson(),
                a.getScanStatus()
        );
    }

    private String resolveMediaUrl(Long mediaObjectId, String fallbackKey, boolean thumbnail) {
        if (mediaObjectId != null && mediaObjectRepository != null && mediaUrlService != null) {
            try {
                var moOpt = mediaObjectRepository.findById(mediaObjectId);
                if (moOpt.isPresent()) {
                    return thumbnail ? mediaUrlService.generateThumbnailUrl(moOpt.get()) : mediaUrlService.generateUrl(moOpt.get());
                }
            } catch (Exception ignored) {}
        }
        if (fallbackKey != null && fallbackKey.startsWith("http") && mediaUrlService != null) {
            return mediaUrlService.resolveStoredUrl(fallbackKey);
        }
        return fallbackKey != null && fallbackKey.startsWith("http") ? fallbackKey : null;
    }

    private CommConversationDtos.MemberView toMemberView(
            CommConversationMember m,
            AppUser user,
            CommUserPreference pref,
            ChatPresenceResponse presence) {
        boolean allowOnline = pref == null || Boolean.TRUE.equals(pref.getShowOnlineStatus());
        boolean allowLastSeen = pref == null || Boolean.TRUE.equals(pref.getShowLastSeen());
        boolean online = allowOnline && presence != null && presence.isOnline();
        LocalDateTime lastSeenAt = (allowLastSeen && presence != null && presence.lastSeenAt() != null)
                ? LocalDateTime.ofInstant(presence.lastSeenAt(), ZoneOffset.UTC)
                : null;
        String flatNo = user != null
                ? ((user.getBlock() != null ? user.getBlock() + "-" : "") + (user.getFlatNo() != null ? user.getFlatNo() : ""))
                : null;
        return new CommConversationDtos.MemberView(
                m.getUserId(),
                user != null ? user.getFullName() : ("User #" + m.getUserId()),
                m.getRole().name(),
                flatNo != null && !flatNo.isBlank() ? flatNo : null,
                online,
                lastSeenAt,
                m.getLastDeliveredSeq() != null ? m.getLastDeliveredSeq() : 0L,
                m.getLastReadSeq() != null ? m.getLastReadSeq() : 0L,
                m.getJoinedAt()
        );
    }

    private CommMessageDtos.MessagePreviewView buildReplyPreview(
            UUID replyId,
            Map<UUID, CommMessage> localCache,
            Map<Long, AppUser> sendersById) {
        if (replyId == null) return null;
        CommMessage target = localCache.get(replyId);
        if (target == null) {
            target = messageRepository.findFirstById(replyId).orElse(null);
        }
        if (target == null) return null;
        String senderName = sendersById.containsKey(target.getSenderId())
                ? sendersById.get(target.getSenderId()).getFullName()
                : userRepository.findById(target.getSenderId()).map(AppUser::getFullName).orElse("User #" + target.getSenderId());
        String preview = Boolean.TRUE.equals(target.getIsDeleted()) ? "This message was deleted"
                : (target.getContent() != null && target.getContent().length() > 80 ? target.getContent().substring(0, 77) + "..." : target.getContent());
        return new CommMessageDtos.MessagePreviewView(target.getId(), target.getSenderId(), senderName, target.getMessageType(), preview);
    }

    private List<CommMessageDtos.ReactionSummary> summarizeReactions(List<CommMessageReaction> reactions, Long viewerUserId) {
        if (reactions.isEmpty()) return List.of();
        Map<String, List<Long>> usersByEmoji = new LinkedHashMap<>();
        for (CommMessageReaction r : reactions) {
            usersByEmoji.computeIfAbsent(r.getEmoji(), k -> new ArrayList<>()).add(r.getUserId());
        }
        List<CommMessageDtos.ReactionSummary> list = new ArrayList<>(usersByEmoji.size());
        usersByEmoji.forEach((emoji, userIds) -> list.add(new CommMessageDtos.ReactionSummary(
                emoji,
                userIds.size(),
                viewerUserId != null && userIds.contains(viewerUserId),
                userIds
        )));
        return list;
    }

    private void enrichPollVotes(UUID messageId, Map<String, Object> metadata, Long viewerUserId) {
        List<CommPollVote> votes = pollVoteRepository.findByMessageId(messageId);
        Map<String, Long> counts = votes.stream().collect(Collectors.groupingBy(CommPollVote::getOptionId, Collectors.counting()));
        List<String> myVotes = viewerUserId == null ? List.of() : votes.stream()
                .filter(v -> Objects.equals(v.getUserId(), viewerUserId))
                .map(CommPollVote::getOptionId)
                .toList();
        metadata.put("voteCounts", counts);
        metadata.put("totalVotes", votes.size());
        metadata.put("myVotes", myVotes);
    }

    public Map<String, Object> parseMetadata(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    public String writeMetadata(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            return null;
        }
    }
}
