package com.manacommunity.api.comm;

import com.manacommunity.api.chat.engine.ChatModerationEngine;
import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.dto.CommMessageDtos;
import com.manacommunity.api.comm.entity.*;
import com.manacommunity.api.comm.enums.CommConversationScope;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.enums.CommMemberRole;
import com.manacommunity.api.comm.enums.CommMessageType;
import com.manacommunity.api.comm.repository.*;
import com.manacommunity.api.comm.service.CommEngineService;
import com.manacommunity.api.comm.service.CommOutboxService;
import com.manacommunity.api.comm.service.CommRedisStateService;
import com.manacommunity.api.comm.service.CommViewAssembler;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.platform.websocket.ChatEventRedisPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unified Communication Engine Unit Tests")
class CommEngineServiceTest {

    @Mock private CommConversationRepository conversationRepository;
    @Mock private CommConversationMemberRepository memberRepository;
    @Mock private CommConversationSequenceRepository sequenceRepository;
    @Mock private CommMessageRepository messageRepository;
    @Mock private CommAttachmentRepository attachmentRepository;
    @Mock private CommMessageEditHistoryRepository editHistoryRepository;
    @Mock private CommMessageReactionRepository reactionRepository;
    @Mock private CommMessageDeliveryReceiptRepository deliveryReceiptRepository;
    @Mock private CommMessageReadReceiptRepository readReceiptRepository;
    @Mock private CommMessageMentionRepository mentionRepository;
    @Mock private CommGroupInvitationRepository invitationRepository;
    @Mock private CommStarredMessageRepository starredRepository;
    @Mock private CommBlockedUserRepository blockedUserRepository;
    @Mock private CommUserPreferenceRepository preferenceRepository;
    @Mock private CommPollVoteRepository pollVoteRepository;
    @Mock private AppUserRepository userRepository;
    @Mock private CommRedisStateService redisStateService;
    @Mock private CommOutboxService outboxService;
    @Mock private CommViewAssembler viewAssembler;
    @Mock private ChatModerationEngine moderationEngine;
    @Mock private CommunityMembershipService membershipService;
    @Mock private ChatEventRedisPublisher eventPublisher;
    @Mock private ApplicationEventPublisher domainEventPublisher;
    @Mock private AuditService auditService;

    @InjectMocks
    private CommEngineService engine;

    private AppUser alice;
    private AppUser bob;
    private UUID convId;
    private CommConversation groupConv;
    private CommConversationMember aliceMember;

    @BeforeEach
    void setUp() {
        Community community = Community.builder().id(1L).name("Greenwoods").build();
        alice = AppUser.builder().id(10L).fullName("Alice").community(community).build();
        bob = AppUser.builder().id(20L).fullName("Bob").community(community).build();
        convId = UuidV7Generator.next();
        groupConv = CommConversation.builder()
                .id(convId)
                .communityId(1L)
                .scope(CommConversationScope.SINGLE_COMMUNITY)
                .type(CommConversationType.GROUP)
                .title("Block A Lounge")
                .broadcastOnly(false)
                .isActive(true)
                .lastMessageSeq(0L)
                .createdAt(LocalDateTime.now())
                .build();
        aliceMember = CommConversationMember.builder()
                .id(UuidV7Generator.next())
                .conversationId(convId)
                .userId(10L)
                .role(CommMemberRole.MEMBER)
                .isActive(true)
                .lastReadSeq(0L)
                .lastDeliveredSeq(0L)
                .build();
    }

    @Test
    @DisplayName("Deduplicates identical clientMessageId without incrementing sequence")
    void deduplicatesClientMessageId() {
        UUID clientMsgId = UUID.randomUUID();
        UUID existingMsgId = UuidV7Generator.next();
        CommMessage existing = CommMessage.builder()
                .id(existingMsgId)
                .conversationId(convId)
                .seqNo(4L)
                .senderId(10L)
                .clientMessageId(clientMsgId)
                .messageType(CommMessageType.TEXT)
                .content("Hello")
                .createdAt(LocalDateTime.now())
                .build();

        when(redisStateService.allowRate(eq("msg"), eq(10L), anyInt(), any(Duration.class))).thenReturn(true);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(groupConv));
        when(memberRepository.findByConversationIdAndUserId(convId, 10L)).thenReturn(Optional.of(aliceMember));
        when(memberRepository.findByConversationIdAndIsActiveTrue(convId)).thenReturn(List.of(aliceMember));
        when(sequenceRepository.findForUpdateByConversationId(convId))
                .thenReturn(Optional.of(CommConversationSequence.builder().conversationId(convId).nextSeq(4L).build()));
        when(messageRepository.findFirstByConversationIdAndSenderIdAndClientMessageId(convId, 10L, clientMsgId))
                .thenReturn(Optional.of(existing));
        when(viewAssembler.toMessageView(existing, 10L)).thenReturn(new CommMessageDtos.MessageView(
                existingMsgId, convId, 4L, 10L, "Alice", clientMsgId, CommMessageType.TEXT,
                "Hello", null, null, null, null, false, false, false, false,
                List.of(), List.of(), List.of(), 0, 0, existing.getCreatedAt(), null
        ));

        CommMessageDtos.MessageView result = engine.sendMessage(
                10L, convId,
                new CommMessageDtos.SendMessageRequest(clientMsgId, CommMessageType.TEXT, "Hello", null, null, List.of())
        );

        assertEquals(existingMsgId, result.id());
        assertEquals(4L, result.seqNo());
        verify(messageRepository, never()).save(any());
        verify(outboxService).runAfterCommit(any());
    }

    @Test
    @DisplayName("Blocks regular member from posting in broadcast channel")
    void rejectsMemberPostingInBroadcastChannel() {
        groupConv.setType(CommConversationType.ADMIN_BROADCAST);
        groupConv.setBroadcastOnly(true);

        when(redisStateService.allowRate(eq("msg"), eq(10L), anyInt(), any(Duration.class))).thenReturn(true);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(groupConv));
        when(memberRepository.findByConversationIdAndUserId(convId, 10L)).thenReturn(Optional.of(aliceMember));

        assertThrows(AccessDeniedException.class, () -> engine.sendMessage(
                10L, convId,
                new CommMessageDtos.SendMessageRequest(UUID.randomUUID(), CommMessageType.TEXT, "Test", null, null, List.of())
        ));
    }

    @Test
    @DisplayName("Prevents direct chat creation when users have a block")
    void rejectsDirectChatBetweenBlockedUsers() {
        when(blockedUserRepository.isBlockedEitherWay(10L, 20L)).thenReturn(true);
        assertThrows(AccessDeniedException.class, () -> engine.createOrGetDirect(10L, 20L));
    }

    @Test
    @DisplayName("Persists new message monotonically under sequence lock and enqueues outbox")
    void sendsNewMessageWithSequenceAndOutbox() {
        UUID clientMsgId = UUID.randomUUID();
        when(redisStateService.allowRate(eq("msg"), eq(10L), anyInt(), any(Duration.class))).thenReturn(true);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(groupConv));
        when(memberRepository.findByConversationIdAndUserId(convId, 10L)).thenReturn(Optional.of(aliceMember));
        CommConversationMember bobMember = CommConversationMember.builder()
                .id(UuidV7Generator.next()).conversationId(convId).userId(20L).role(CommMemberRole.MEMBER).isActive(true).build();
        when(memberRepository.findByConversationIdAndIsActiveTrue(convId)).thenReturn(List.of(aliceMember, bobMember));
        when(sequenceRepository.findForUpdateByConversationId(convId))
                .thenReturn(Optional.of(CommConversationSequence.builder().conversationId(convId).nextSeq(10L).build()));
        when(messageRepository.findFirstByConversationIdAndSenderIdAndClientMessageId(convId, 10L, clientMsgId))
                .thenReturn(Optional.empty());
        when(moderationEngine.maskSensitiveInfo(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(10L)).thenReturn(Optional.of(alice));
        when(outboxService.enqueue(eq(convId), eq("MESSAGE_NEW"), any()))
                .thenReturn(CommOutboxEvent.builder().id(UuidV7Generator.next()).createdAt(LocalDateTime.now()).build());
        when(viewAssembler.toMessageView(any(CommMessage.class), eq(10L))).thenAnswer(inv -> {
            CommMessage m = inv.getArgument(0);
            return new CommMessageDtos.MessageView(
                    m.getId(), convId, m.getSeqNo(), 10L, "Alice", clientMsgId, CommMessageType.TEXT,
                    m.getContent(), null, null, null, null, false, false, false, false,
                    List.of(), List.of(), List.of(), 0, 0, m.getCreatedAt(), null);
        });

        CommMessageDtos.MessageView res = engine.sendMessage(
                10L, convId,
                new CommMessageDtos.SendMessageRequest(clientMsgId, CommMessageType.TEXT, "Evening update!", null, null, List.of())
        );

        assertEquals(11L, res.seqNo());
        assertEquals("Evening update!", res.content());
        verify(sequenceRepository).save(argThat(seq -> seq.getNextSeq() == 11L));
        verify(redisStateService).incrementUnread(20L, convId);
        verify(outboxService).enqueue(eq(convId), eq("MESSAGE_NEW"), any());
        verify(outboxService).runAfterCommit(any());
    }

    @Test
    @DisplayName("Rejects empty message without attachments")
    void rejectsEmptyMessage() {
        when(redisStateService.allowRate(eq("msg"), eq(10L), anyInt(), any(Duration.class))).thenReturn(true);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(groupConv));
        when(memberRepository.findByConversationIdAndUserId(convId, 10L)).thenReturn(Optional.of(aliceMember));
        when(memberRepository.findByConversationIdAndIsActiveTrue(convId)).thenReturn(List.of(aliceMember));

        assertThrows(InvalidInputException.class, () -> engine.sendMessage(
                10L, convId,
                new CommMessageDtos.SendMessageRequest(UUID.randomUUID(), CommMessageType.TEXT, "   ", null, null, List.of())
        ));
    }

    @Test
    @DisplayName("Resolves numeric legacy conversation id via comm_conversation.legacy_id")
    void resolvesLegacyConversationId() {
        when(conversationRepository.findByLegacyId(99L)).thenReturn(Optional.of(groupConv));
        UUID resolved = engine.resolveConversationUuid("99");
        assertEquals(convId, resolved);
    }

    @Test
    @DisplayName("Saves edit history and blocks non-sender from editing")
    void editsOwnMessageWithHistoryAndRejectsOthers() {
        UUID msgId = UuidV7Generator.next();
        CommMessage msg = CommMessage.builder()
                .id(msgId).conversationId(convId).seqNo(2L).senderId(10L)
                .messageType(CommMessageType.TEXT).content("Original").isDeleted(false)
                .createdAt(LocalDateTime.now()).build();

        when(memberRepository.findByConversationIdAndUserId(convId, 10L)).thenReturn(Optional.of(aliceMember));
        when(messageRepository.findFirstById(msgId)).thenReturn(Optional.of(msg));
        when(moderationEngine.maskSensitiveInfo("Updated text")).thenReturn("Updated text");
        when(viewAssembler.toMessageView(msg, 10L)).thenReturn(new CommMessageDtos.MessageView(
                msgId, convId, 2L, 10L, "Alice", null, CommMessageType.TEXT,
                "Updated text", null, null, null, null, true, false, false, false,
                List.of(), List.of(), List.of(), 0, 0, msg.getCreatedAt(), LocalDateTime.now()));

        CommMessageDtos.MessageView edited = engine.editMessage(10L, convId, msgId, "Updated text");
        assertTrue(edited.isEdited());
        verify(editHistoryRepository).save(argThat(h -> "Original".equals(h.getPreviousContent())));

        CommConversationMember bobMember = CommConversationMember.builder()
                .id(UuidV7Generator.next()).conversationId(convId).userId(20L).role(CommMemberRole.MEMBER).isActive(true).build();
        when(memberRepository.findByConversationIdAndUserId(convId, 20L)).thenReturn(Optional.of(bobMember));
        assertThrows(AccessDeniedException.class, () -> engine.editMessage(20L, convId, msgId, "Hack"));
    }
}
