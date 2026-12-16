package com.manacommunity.api.comm.service;

import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.dto.CommMessageDtos;
import com.manacommunity.api.comm.entity.CommConversation;
import com.manacommunity.api.comm.entity.CommConversationSequence;
import com.manacommunity.api.comm.enums.CommConversationScope;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.enums.CommMemberRole;
import com.manacommunity.api.comm.enums.CommMessageType;
import com.manacommunity.api.comm.repository.CommConversationMemberRepository;
import com.manacommunity.api.comm.repository.CommConversationRepository;
import com.manacommunity.api.comm.repository.CommConversationSequenceRepository;
import com.manacommunity.api.dto.chat.ChatMessageResponse;
import com.manacommunity.api.dto.chat.ConversationResponse;
import com.manacommunity.api.model.Conversation;
import com.manacommunity.api.model.ConversationParticipant;
import com.manacommunity.api.repository.ConversationParticipantRepository;
import com.manacommunity.api.repository.ConversationRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Bridges mutations on the legacy Stack A ChatService (/api/chat/*) into the unified
 * CommEngineService (comm_* tables + 14-event STOMP topics) without altering any existing
 * legacy REST/unit contracts.
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class CommLegacyBridgeAspect {

    private final CommConversationRepository commConversationRepository;
    private final CommConversationMemberRepository commMemberRepository;
    private final CommConversationSequenceRepository commSequenceRepository;
    private final CommEngineService commEngineService;
    private final ConversationRepository legacyConversationRepository;
    private final ConversationParticipantRepository legacyParticipantRepository;

    @AfterReturning(
            pointcut = "execution(* com.manacommunity.api.service.ChatService.createGroup(..)) && args(creator, ..)",
            returning = "response"
    )
    public void onLegacyGroupCreated(AppUser creator, ConversationResponse response) {
        if (response == null || response.id() == null || creator == null) return;
        try {
            ensureLegacyBridged(response.id(), creator.getId());
        } catch (Exception e) {
            log.warn("Legacy group bridge sync failed for convId={}: {}", response.id(), e.getMessage());
        }
    }

    @AfterReturning(
            pointcut = "execution(* com.manacommunity.api.service.ChatService.startDirect(..)) && args(actor, ..)",
            returning = "response"
    )
    public void onLegacyDirectStarted(AppUser actor, ConversationResponse response) {
        if (response == null || response.id() == null || actor == null) return;
        try {
            ensureLegacyBridged(response.id(), actor.getId());
        } catch (Exception e) {
            log.warn("Legacy direct bridge sync failed for convId={}: {}", response.id(), e.getMessage());
        }
    }

    @AfterReturning(
            pointcut = "execution(* com.manacommunity.api.service.ChatService.addGroupMembers(..)) && args(actor, conversationId, memberIds)"
    )
    public void onLegacyMembersAdded(AppUser actor, Long conversationId, List<Long> memberIds) {
        if (conversationId == null || memberIds == null || memberIds.isEmpty()) return;
        try {
            CommConversation conv = ensureLegacyBridged(conversationId, actor != null ? actor.getId() : null);
            if (conv != null && actor != null) {
                commEngineService.addMembers(actor.getId(), conv.getId(),
                        new CommConversationDtos.ManageMembersRequest(memberIds, CommMemberRole.MEMBER));
            }
        } catch (Exception e) {
            log.warn("Legacy addMembers bridge sync failed for convId={}: {}", conversationId, e.getMessage());
        }
    }

    @AfterReturning(
            pointcut = "execution(* com.manacommunity.api.service.ChatService.sendMessage(..)) && args(sender, conversationId, ..)",
            returning = "msgResponse"
    )
    public void onLegacySendMessage(AppUser sender, Long conversationId, ChatMessageResponse msgResponse) {
        if (sender == null || conversationId == null || msgResponse == null) return;
        try {
            CommConversation conv = ensureLegacyBridged(conversationId, sender.getId());
            if (conv == null) return;
            UUID deterministicClientId = UUID.nameUUIDFromBytes(
                    ("legacy-chat-msg-" + msgResponse.id()).getBytes(StandardCharsets.UTF_8));
            commEngineService.sendMessage(
                    sender.getId(),
                    conv.getId(),
                    new CommMessageDtos.SendMessageRequest(
                            deterministicClientId,
                            CommMessageType.TEXT,
                            msgResponse.content(),
                            null,
                            null,
                            List.of()
                    )
            );
        } catch (Exception e) {
            log.warn("Legacy sendMessage bridge sync failed for convId={} msgId={}: {}",
                    conversationId, msgResponse.id(), e.getMessage());
        }
    }

    @AfterReturning(
            pointcut = "execution(* com.manacommunity.api.service.ChatService.markRead(..)) && args(user, conversationId)"
    )
    public void onLegacyMarkRead(AppUser user, Long conversationId) {
        if (user == null || conversationId == null) return;
        try {
            commConversationRepository.findByLegacyId(conversationId).ifPresent(conv ->
                    commEngineService.markRead(user.getId(), conv.getId(), null));
        } catch (Exception e) {
            log.debug("Legacy markRead bridge sync ignored: {}", e.getMessage());
        }
    }

    private CommConversation ensureLegacyBridged(Long legacyConvId, Long creatorId) {
        return commConversationRepository.findByLegacyId(legacyConvId).orElseGet(() -> {
            Conversation legacy = legacyConversationRepository.findById(legacyConvId).orElse(null);
            if (legacy == null) return null;

            List<ConversationParticipant> participants = legacyParticipantRepository.findByConversationId(legacyConvId);
            List<Long> memberIds = participants.stream()
                    .map(p -> p.getUser().getId())
                    .toList();

            CommConversationType type = "GROUP".equalsIgnoreCase(legacy.getType())
                    ? CommConversationType.GROUP
                    : CommConversationType.DIRECT;

            UUID newId = UUID.nameUUIDFromBytes(("legacy-chat-conv-" + legacyConvId).getBytes(StandardCharsets.UTF_8));
            LocalDateTime now = legacy.getCreatedAt() != null ? legacy.getCreatedAt() : LocalDateTime.now();
            CommConversation created = CommConversation.builder()
                    .id(newId)
                    .legacyId(legacyConvId)
                    .communityId(legacy.getCommunity() != null ? legacy.getCommunity().getId() : null)
                    .scope(CommConversationScope.SINGLE_COMMUNITY)
                    .type(type)
                    .title(legacy.getTitle())
                    .lastMessagePreview(legacy.getLastMessage())
                    .lastMessageAt(legacy.getLastMessageAt() != null ? legacy.getLastMessageAt() : now)
                    .lastMessageSeq(0L)
                    .isActive(true)
                    .createdBy(creatorId)
                    .createdAt(now)
                    .updatedAt(LocalDateTime.now())
                    .build();
            commConversationRepository.save(created);
            commSequenceRepository.save(CommConversationSequence.builder()
                    .conversationId(newId)
                    .nextSeq(0L)
                    .updatedAt(now)
                    .build());

            for (Long uid : memberIds) {
                if (commMemberRepository.findByConversationIdAndUserId(newId, uid).isEmpty()) {
                    commMemberRepository.save(com.manacommunity.api.comm.entity.CommConversationMember.builder()
                            .id(com.manacommunity.api.comm.util.UuidV7Generator.next())
                            .conversationId(newId)
                            .userId(uid)
                            .role(uid.equals(creatorId) && type == CommConversationType.GROUP
                                    ? CommMemberRole.OWNER : CommMemberRole.MEMBER)
                            .isActive(true)
                            .joinedAt(now)
                            .build());
                }
            }
            return created;
        });
    }
}
