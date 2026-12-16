package com.manacommunity.api.service;

import com.manacommunity.api.dto.chat.ChatContactResponse;
import com.manacommunity.api.dto.chat.ChatMessageResponse;
import com.manacommunity.api.dto.chat.ChatPresenceResponse;
import com.manacommunity.api.dto.chat.ConversationResponse;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.ChatMessage;
import com.manacommunity.api.model.Conversation;
import com.manacommunity.api.model.ConversationParticipant;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.repository.ChatMessageRepository;
import com.manacommunity.api.repository.ConversationParticipantRepository;
import com.manacommunity.api.repository.ConversationRepository;

import com.manacommunity.api.util.HtmlSanitizer;
import com.manacommunity.platform.websocket.ChatEventRedisPublisher;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * REST-backed 1:1 and group chat. Conversations are scoped to participants;
 * every read verifies the caller is a member before returning anything.
 */
@Service
@RequiredArgsConstructor
public class ChatService {

    private static final LocalDateTime EPOCH = LocalDateTime.of(1970, 1, 1, 0, 0);

    private final ConversationRepository conversationRepository;
    private final ConversationParticipantRepository participantRepository;
    private final ChatMessageRepository messageRepository;
    private final AppUserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final MeterRegistry meterRegistry;

    @Autowired(required = false)
    private ChatPresenceService chatPresenceService;

    @Autowired(required = false)
    private ChatEventRedisPublisher chatEventRedisPublisher;

    @Autowired(required = false)
    private CommunityMembershipService communityMembershipService;

    public void setChatPresenceService(ChatPresenceService chatPresenceService) {
        this.chatPresenceService = chatPresenceService;
    }

    public void setChatEventRedisPublisher(ChatEventRedisPublisher chatEventRedisPublisher) {
        this.chatEventRedisPublisher = chatEventRedisPublisher;
    }

    // ── Conversations list ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ConversationResponse> getConversations(AppUser currentUser) {
        List<ConversationParticipant> memberships =
                participantRepository.findByUserIdOrderByConversationLastMessageAtDesc(currentUser.getId());

        // Pre-resolve direct contacts so presence can be batch-fetched in a single Redis multiGet.
        List<AppUser> directPartners = new ArrayList<>();
        Map<Long, AppUser> partnerByConversationId = new java.util.HashMap<>();
        for (ConversationParticipant membership : memberships) {
            Conversation conv = membership.getConversation();
            if (!"GROUP".equalsIgnoreCase(conv.getType())) {
                AppUser partner = participantRepository.findByConversationId(conv.getId()).stream()
                        .map(ConversationParticipant::getUser)
                        .filter(u -> !u.getId().equals(currentUser.getId()))
                        .findFirst()
                        .orElse(null);
                if (partner != null) {
                    directPartners.add(partner);
                    partnerByConversationId.put(conv.getId(), partner);
                }
            }
        }

        Map<Long, ChatPresenceResponse> presenceMap = resolvePresenceMap(
                directPartners.stream().map(AppUser::getId).toList());

        List<ConversationResponse> result = new ArrayList<>(memberships.size());
        for (ConversationParticipant membership : memberships) {
            AppUser partner = partnerByConversationId.get(membership.getConversation().getId());
            ChatPresenceResponse presence = partner != null ? presenceMap.get(partner.getId()) : null;
            result.add(toConversationResponse(membership, currentUser.getId(), partner, presence));
        }
        return result;
    }

    // ── Find-or-create a 1:1 thread ───────────────────────────────────────

    @Transactional
    public ConversationResponse startDirect(AppUser currentUser, Long otherUserId) {
        if (otherUserId == null || otherUserId.equals(currentUser.getId())) {
            throw new InvalidInputException("A valid other user is required to start a conversation.");
        }
        AppUser other = userRepository.findById(otherUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", String.valueOf(otherUserId)));

        List<Long> existing = conversationRepository.findDirectConversationIds(currentUser.getId(), otherUserId);
        Conversation conversation;
        if (!existing.isEmpty()) {
            conversation = conversationRepository.findById(existing.get(0))
                    .orElseThrow(() -> new ResourceNotFoundException("Conversation", existing.get(0)));
        } else {
            conversation = conversationRepository.save(Conversation.builder()
                    .type("DIRECT")
                    .community(currentUser.getCommunity())
                    .build());
            participantRepository.save(ConversationParticipant.builder()
                    .conversation(conversation).user(currentUser).build());
            participantRepository.save(ConversationParticipant.builder()
                    .conversation(conversation).user(other).build());
        }

        ConversationParticipant membership = participantRepository
                .findByConversationIdAndUserId(conversation.getId(), currentUser.getId())
                .orElseThrow(() -> new UnauthorizedActionException("open conversation " + conversation.getId()));
        ChatPresenceResponse presence = chatPresenceService != null
                ? chatPresenceService.getPresence(other.getId())
                : null;
        return toConversationResponse(membership, currentUser.getId(), other, presence);
    }

    // ── Messages ──────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getMessages(AppUser currentUser, Long conversationId) {
        requireMembership(conversationId, currentUser.getId());
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId).stream()
                .map(this::toMessageResponse)
                .toList();
    }

    @Transactional
    public ChatMessageResponse sendMessage(AppUser currentUser, Long conversationId, String content) {
        if (content == null || content.isBlank()) {
            throw new InvalidInputException("Message content must not be empty.");
        }
        ConversationParticipant membership = requireMembership(conversationId, currentUser.getId());
        Conversation conversation = membership.getConversation();

        ChatMessage message = messageRepository.save(ChatMessage.builder()
                .conversation(conversation)
                .sender(currentUser)
                .type("TEXT")
                .content(HtmlSanitizer.sanitizePlainText(content.trim()))
                .build());

        conversation.setLastMessage(message.getContent());
        conversation.setLastMessageAt(message.getCreatedAt());
        conversationRepository.save(conversation);

        // The sender has implicitly read their own message and is actively online.
        membership.setLastReadAt(message.getCreatedAt());
        participantRepository.save(membership);
        if (chatPresenceService != null) {
            chatPresenceService.recordHeartbeat(currentUser.getId());
        }

        ChatMessageResponse response = toMessageResponse(message);

        // Metric: count every successfully-persisted chat message. Tagged by
        // conversation type so DIRECT vs GROUP traffic is separable in Grafana.
        meterRegistry.counter("chat.messages.sent", "type", conversation.getType()).increment();

        // ── Real-time push ────────────────────────────────────────────────
        // 1. Everyone viewing this thread gets the message instantly.
        publishChatEvent("/topic/conversation/" + conversation.getId(), response);
        // 2. Each participant's client updates its conversation-list row in place
        //    (last message + unread badge) — no refetch needed.
        ChatConversationEvent event = new ChatConversationEvent(
                conversation.getId(),
                message.getContent(),
                message.getCreatedAt(),
                currentUser.getId());
        for (ConversationParticipant p : participantRepository.findByConversationId(conversation.getId())) {
            publishChatEvent("/topic/chat-user/" + p.getUser().getId(), event);
        }

        return response;
    }

    /** Conversation-list update pushed to each participant (replaces a client-side refetch). */
    public record ChatConversationEvent(Long conversationId, String lastMessage,
                                        LocalDateTime lastMessageAt, Long senderId) {}

    /** Typing indicator broadcast to participants subscribed to a conversation thread. */
    public record ChatTypingEvent(Long userId, String name, boolean typing) {}

    @Transactional(readOnly = true)
    public void sendTyping(Long userId, Long conversationId, boolean typing) {
        if (userId == null || conversationId == null) return;
        ConversationParticipant membership = requireMembership(conversationId, userId);
        if (chatPresenceService != null) {
            chatPresenceService.recordHeartbeat(userId);
        }
        AppUser sender = membership.getUser();
        String senderName = sender != null && sender.getFullName() != null ? sender.getFullName() : "Someone";
        publishChatEvent(
                "/topic/conversation/" + conversationId + "/typing",
                new ChatTypingEvent(userId, senderName, typing));
    }

    @Transactional(readOnly = true)
    public ChatPresenceResponse getUserPresence(AppUser currentUser, Long targetUserId) {
        if (targetUserId == null) {
            throw new InvalidInputException("Target userId is required.");
        }
        AppUser target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", String.valueOf(targetUserId)));

        if (!currentUser.getId().equals(targetUserId) && !sharesCommunity(currentUser, target)) {
            throw new UnauthorizedActionException("view presence for user " + targetUserId);
        }
        return chatPresenceService != null
                ? chatPresenceService.getPresence(targetUserId)
                : new ChatPresenceResponse(targetUserId, false, null);
    }

    public ChatPresenceResponse recordHeartbeat(Long userId) {
        return chatPresenceService != null
                ? chatPresenceService.recordHeartbeat(userId)
                : new ChatPresenceResponse(userId, false, null);
    }

    @Transactional
    public void markRead(AppUser currentUser, Long conversationId) {
        ConversationParticipant membership = requireMembership(conversationId, currentUser.getId());
        membership.setLastReadAt(LocalDateTime.now());
        participantRepository.save(membership);
    }

    // ── Contacts to start a chat with (community members) ─────────────────

    @Transactional(readOnly = true)
    public List<ChatContactResponse> getContacts(AppUser currentUser) {
        if (currentUser.getCommunity() == null) {
            return List.of();
        }
        List<AppUser> peers = userRepository.findByCommunityId(currentUser.getCommunity().getId()).stream()
                .filter(u -> !u.getId().equals(currentUser.getId()))
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .toList();
        Map<Long, ChatPresenceResponse> presenceMap = resolvePresenceMap(
                peers.stream().map(AppUser::getId).toList());
        return peers.stream()
                .map(u -> toContactResponse(u, presenceMap.get(u.getId())))
                .toList();
    }

    // ── Group Chat Management ─────────────────────────────────────────────

    @Transactional
    public ConversationResponse createGroup(AppUser currentUser, String title, List<Long> participantUserIds) {
        String normalizedTitle = normalizeGroupTitle(title);
        Long communityId = currentUser.getCommunity() != null ? currentUser.getCommunity().getId() : null;

        // Idempotent lookup: return existing group in the same community if caller is already a member.
        List<Conversation> existingGroups = conversationRepository.findGroupByTitleAndCommunity(normalizedTitle, communityId);
        for (Conversation existing : existingGroups) {
            ConversationParticipant existingMembership = participantRepository
                    .findByConversationIdAndUserId(existing.getId(), currentUser.getId())
                    .orElse(null);
            if (existingMembership != null) {
                addMembersInternal(existing, currentUser, participantUserIds);
                return toConversationResponse(existingMembership, currentUser.getId(), null, null);
            }
        }

        Conversation conversation = Conversation.builder()
                .type("GROUP")
                .title(normalizedTitle)
                .community(currentUser.getCommunity())
                .build();
        Conversation savedConversation = conversationRepository.save(conversation);

        ConversationParticipant savedCreator = participantRepository.save(ConversationParticipant.builder()
                .conversation(savedConversation)
                .user(currentUser)
                .lastReadAt(LocalDateTime.now())
                .build());

        addMembersInternal(savedConversation, currentUser, participantUserIds);

        return toConversationResponse(savedCreator, currentUser.getId(), null, null);
    }

    /**
     * Idempotently creates or updates a community GROUP conversation for a sports team/squad.
     * Adds all supplied users as participants without duplicating threads or memberships.
     */
    @Transactional
    public ConversationResponse ensureGroupForCommunity(
            com.manacommunity.api.model.Community community,
            AppUser primaryUser,
            String title,
            List<Long> memberUserIds) {
        String normalizedTitle = normalizeGroupTitle(title);
        Long communityId = community != null ? community.getId()
                : (primaryUser != null && primaryUser.getCommunity() != null ? primaryUser.getCommunity().getId() : null);

        List<Conversation> existingGroups = conversationRepository.findGroupByTitleAndCommunity(normalizedTitle, communityId);
        Conversation group = existingGroups.isEmpty() ? null : existingGroups.get(0);
        if (group == null) {
            group = conversationRepository.save(Conversation.builder()
                    .type("GROUP")
                    .title(normalizedTitle)
                    .community(community != null ? community : (primaryUser != null ? primaryUser.getCommunity() : null))
                    .build());
        }

        List<Long> allIds = new ArrayList<>();
        if (primaryUser != null && primaryUser.getId() != null) {
            allIds.add(primaryUser.getId());
        }
        if (memberUserIds != null) {
            allIds.addAll(memberUserIds);
        }
        addMembersInternal(group, primaryUser, allIds);

        if (primaryUser != null && primaryUser.getId() != null) {
            ConversationParticipant membership = participantRepository
                    .findByConversationIdAndUserId(group.getId(), primaryUser.getId())
                    .orElse(null);
            if (membership != null) {
                return toConversationResponse(membership, primaryUser.getId(), null, null);
            }
        }
        return new ConversationResponse(group.getId(), group.getType(), group.getTitle(), true, null,
                group.getLastMessage(), group.getLastMessageAt(), 0L);
    }

    @Transactional
    public void addGroupMembers(AppUser currentUser, Long conversationId, List<Long> memberIds) {
        requireMembership(conversationId, currentUser.getId());
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation", "id", String.valueOf(conversationId)));
        addMembersInternal(conversation, currentUser, memberIds);
    }

    private String normalizeGroupTitle(String title) {
        if (title == null || title.trim().isEmpty()) {
            throw new InvalidInputException("Group title is required");
        }
        String sanitized = HtmlSanitizer.sanitizePlainText(title.trim());
        if (sanitized.isEmpty()) {
            throw new InvalidInputException("Group title is required");
        }
        return sanitized.length() > 120 ? sanitized.substring(0, 120) : sanitized;
    }

    private void addMembersInternal(Conversation conversation, AppUser actor, List<Long> memberIds) {
        if (memberIds == null || memberIds.isEmpty()) return;
        Long convCommunityId = conversation.getCommunity() != null ? conversation.getCommunity().getId() : null;
        boolean actorIsSuperAdmin = actor != null && actor.hasRole("SUPER_ADMIN");
        java.util.Set<Long> seen = new java.util.LinkedHashSet<>();
        for (Long uid : memberIds) {
            if (uid == null || !seen.add(uid)) continue;
            if (participantRepository.findByConversationIdAndUserId(conversation.getId(), uid).isPresent()) {
                continue;
            }
            userRepository.findById(uid).ifPresent(user -> {
                if (!actorIsSuperAdmin && actor != null && !actor.getId().equals(uid)) {
                    boolean inConvCommunity = convCommunityId != null
                            && user.getCommunity() != null
                            && Objects.equals(convCommunityId, user.getCommunity().getId());
                    if (!inConvCommunity && !sharesCommunity(actor, user)) {
                        return;
                    }
                }
                participantRepository.save(ConversationParticipant.builder()
                        .conversation(conversation)
                        .user(user)
                        .build());
            });
        }
    }

    @Transactional
    public void removeGroupMember(AppUser currentUser, Long conversationId, Long memberUserId) {
        requireMembership(conversationId, currentUser.getId());
        ConversationParticipant participant = participantRepository.findByConversationIdAndUserId(conversationId, memberUserId)
                .orElseThrow(() -> new ResourceNotFoundException("ConversationParticipant", "userId", String.valueOf(memberUserId)));
        participantRepository.delete(participant);
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private ConversationParticipant requireMembership(Long conversationId, Long userId) {
        return participantRepository.findByConversationIdAndUserId(conversationId, userId)
                .orElseThrow(() -> new UnauthorizedActionException("access conversation " + conversationId));
    }

    private ConversationResponse toConversationResponse(
            ConversationParticipant membership,
            Long currentUserId,
            AppUser directPartner,
            ChatPresenceResponse partnerPresence) {
        Conversation conversation = membership.getConversation();
        boolean isGroup = "GROUP".equalsIgnoreCase(conversation.getType());

        ChatContactResponse contact = null;
        if (!isGroup) {
            AppUser partner = directPartner;
            if (partner == null) {
                partner = participantRepository.findByConversationId(conversation.getId()).stream()
                        .map(ConversationParticipant::getUser)
                        .filter(u -> !u.getId().equals(currentUserId))
                        .findFirst()
                        .orElse(null);
            }
            if (partner != null) {
                contact = toContactResponse(partner, partnerPresence);
            }
        }

        LocalDateTime since = membership.getLastReadAt() == null ? EPOCH : membership.getLastReadAt();
        long unread = messageRepository.countUnread(conversation.getId(), since, currentUserId);

        return new ConversationResponse(
                conversation.getId(),
                conversation.getType(),
                conversation.getTitle(),
                isGroup,
                contact,
                conversation.getLastMessage(),
                conversation.getLastMessageAt(),
                unread
        );
    }

    private ChatMessageResponse toMessageResponse(ChatMessage message) {
        AppUser sender = message.getSender();
        return new ChatMessageResponse(
                message.getId(),
                message.getConversation().getId(),
                sender != null ? sender.getId() : null,
                sender != null ? sender.getFullName() : null,
                message.getType(),
                message.getContent(),
                message.getCreatedAt()
        );
    }

    private ChatContactResponse toContactResponse(AppUser user, ChatPresenceResponse presence) {
        boolean isOnline = presence != null && presence.isOnline();
        return new ChatContactResponse(
                user.getId(),
                user.getFullName(),
                mapRole(user.getRole()),
                getInitials(user.getFullName()),
                isOnline,
                "VERIFIED".equalsIgnoreCase(user.getKycStatus()),
                presence != null ? presence.lastSeenAt() : null
        );
    }

    private Map<Long, ChatPresenceResponse> resolvePresenceMap(List<Long> userIds) {
        if (chatPresenceService == null || userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        return chatPresenceService.getPresenceMap(userIds);
    }

    private void publishChatEvent(String destination, Object payload) {
        if (chatEventRedisPublisher != null) {
            chatEventRedisPublisher.publish(destination, payload);
        } else {
            messagingTemplate.convertAndSend(destination, payload);
        }
    }

    private boolean sharesCommunity(AppUser currentUser, AppUser target) {
        if (target.getCommunity() == null) return false;
        Long targetCommunityId = target.getCommunity().getId();
        if (communityMembershipService != null) {
            return communityMembershipService.isUserAuthorizedForCommunity(currentUser.getId(), targetCommunityId);
        }
        return currentUser.getCommunity() != null
                && Objects.equals(currentUser.getCommunity().getId(), targetCommunityId);
    }

    private String getInitials(String fullName) {
        if (fullName == null || fullName.trim().isEmpty()) return "U";
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase();
        return (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1)).toUpperCase();
    }

    private String mapRole(String rawRole) {
        if ("ADMIN".equalsIgnoreCase(rawRole)) return "Admin";
        return "Verified Member";
    }
}
