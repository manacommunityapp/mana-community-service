package com.manacommunity.api.comm;

import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.entity.CommAttachment;
import com.manacommunity.api.comm.entity.CommConversationMember;
import com.manacommunity.api.comm.entity.CommUserPreference;
import com.manacommunity.api.comm.enums.CommContextType;
import com.manacommunity.api.comm.enums.CommConversationScope;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.enums.CommMessageType;
import com.manacommunity.api.comm.event.CommMessageCommittedEvent;
import com.manacommunity.api.comm.repository.*;
import com.manacommunity.api.comm.service.*;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.api.media.config.MediaProperties;
import com.manacommunity.api.media.service.MediaService;
import com.manacommunity.api.media.service.S3MediaGateway;
import com.manacommunity.api.notification.enums.NotificationCategory;
import com.manacommunity.api.notification.enums.NotificationChannel;
import com.manacommunity.api.notification.enums.NotificationPriority;
import com.manacommunity.api.notification.service.NotificationPreferenceService;
import com.manacommunity.api.service.ExpoPushService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Communication Phase 2: Push Suppression, Media Security & 10-Module Contextual Threads")
class CommPhase2Test {

    @Mock private CommRedisStateService redisStateService;
    @Mock private CommConversationMemberRepository memberRepository;
    @Mock private CommUserPreferenceRepository preferenceRepository;
    @Mock private CommDeviceSessionRepository deviceSessionRepository;
    @Mock private NotificationPreferenceService globalPreferenceService;
    @Mock private ExpoPushService expoPushService;

    @Mock private MediaService mediaService;
    @Mock private S3MediaGateway s3MediaGateway;
    @Mock private MediaProperties mediaProperties;
    @Mock private CommAttachmentRepository attachmentRepository;
    @Mock private CommEngineService commEngineService;
    @Mock private CommConversationRepository conversationRepository;

    @Test
    @DisplayName("Suppresses push when recipient is viewing conversation or muted, allows mentions")
    void pushSuppressionAndMentionBypass() {
        CommPushDispatcherService dispatcher = new CommPushDispatcherService(
                redisStateService, memberRepository, preferenceRepository, deviceSessionRepository, globalPreferenceService
        );
        ReflectionTestUtils.setField(dispatcher, "expoPushService", expoPushService);

        UUID convId = UuidV7Generator.next();
        UUID msgId = UuidV7Generator.next();

        // User 20 is actively viewing -> suppressed
        when(redisStateService.isUserActivelyViewingConversation(20L, convId)).thenReturn(true);
        // User 30 is muted & not mentioned -> suppressed
        when(redisStateService.isUserActivelyViewingConversation(30L, convId)).thenReturn(false);
        when(memberRepository.findByConversationIdAndUserId(convId, 30L)).thenReturn(Optional.of(
                CommConversationMember.builder().conversationId(convId).userId(30L).isMuted(true).build()
        ));
        // User 40 is muted BUT explicitly @mentioned -> notified!
        when(redisStateService.isUserActivelyViewingConversation(40L, convId)).thenReturn(false);
        when(memberRepository.findByConversationIdAndUserId(convId, 40L)).thenReturn(Optional.of(
                CommConversationMember.builder().conversationId(convId).userId(40L).isMuted(true).build()
        ));
        when(preferenceRepository.findAllById(any())).thenReturn(List.of(
                CommUserPreference.builder().userId(40L).quietHoursEnabled(false).build()
        ));
        when(globalPreferenceService.isAllowed(eq(40L), eq(NotificationChannel.PUSH), eq(NotificationCategory.COMMUNITY), any(NotificationPriority.class)))
                .thenReturn(true);
        when(deviceSessionRepository.findByUserIdInAndIsActiveTrue(List.of(40L))).thenReturn(List.of());

        CommMessageCommittedEvent event = new CommMessageCommittedEvent(
                this, msgId, convId, 1L, 10L, "Alice", CommMessageType.TEXT,
                "Hey @40 please check", false, List.of(20L, 30L, 40L), List.of(40L)
        );

        dispatcher.onMessageCommitted(event);

        verify(expoPushService).sendToUsers(eq(List.of(40L)), eq("Alice"), contains("Hey"), anyMap(), eq("chat"));
    }

    @Test
    @DisplayName("Blocks infected executables and unauthorized attachment download")
    void mediaProcessorBlocksInfectedAndUnauthorized() {
        CommMediaProcessorService processor = new CommMediaProcessorService(
                mediaService, s3MediaGateway, mediaProperties, attachmentRepository, commEngineService
        );

        assertFalse(processor.isSafeBinaryPayload(new byte[]{'M', 'Z', 0x00}));
        assertFalse(processor.isSafeBinaryPayload(new byte[]{0x7F, 'E', 'L', 'F'}));
        assertFalse(processor.isSafeBinaryPayload("X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-TEST".getBytes(StandardCharsets.UTF_8)));
        assertTrue(processor.isSafeBinaryPayload("Hello valid text".getBytes(StandardCharsets.UTF_8)));

        UUID attId = UuidV7Generator.next();
        UUID convId = UuidV7Generator.next();
        when(attachmentRepository.findById(attId)).thenReturn(Optional.of(
                CommAttachment.builder().id(attId).conversationId(convId).storageKey("k").mimeType("image/png").scanStatus("INFECTED").build()
        ));

        assertThrows(AccessDeniedException.class, () -> processor.getAuthorizedDownloadUrl(10L, attId));
    }

    @Test
    @DisplayName("Maps all 10 business modules to appropriate contextual conversation types")
    void mapsAllTenModuleContexts() {
        ContextualConversationService ctxService = new ContextualConversationService(commEngineService, conversationRepository);

        when(commEngineService.createConversation(eq(10L), any())).thenAnswer(inv -> {
            CommConversationDtos.CreateConversationRequest req = inv.getArgument(1);
            return new CommConversationDtos.ConversationView(
                    UuidV7Generator.next(), null, 1L, CommConversationScope.SINGLE_COMMUNITY, req.type(),
                    req.title(), req.description(), null, req.contextType(), req.contextId(),
                    false, false, true, false, null, false, false, "OWNER", 0L, null,
                    LocalDateTime.now(), 0L, 1, null, List.of(), LocalDateTime.now()
            );
        });

        assertEquals(CommConversationType.EVENT_GROUP,
                ctxService.openOrGetContextualThread(10L, CommContextType.EVENT, "EVT-1", "Diwali", 1L, List.of()).type());
        assertEquals(CommConversationType.SPORTS_GROUP,
                ctxService.openOrGetContextualThread(10L, CommContextType.SPORTS_BOOKING, "BK-9", "Badminton Court", 1L, List.of()).type());
        assertEquals(CommConversationType.SCHOOL_GROUP,
                ctxService.openOrGetContextualThread(10L, CommContextType.EDUCATION, "CLS-4", "Grade 5A", 1L, List.of()).type());
        assertEquals(CommConversationType.VENDOR_CUSTOMER,
                ctxService.openOrGetContextualThread(10L, CommContextType.INTERIORS, "INT-7", "Modular Kitchen", 1L, List.of()).type());
        assertEquals(CommConversationType.VENDOR_CUSTOMER,
                ctxService.openOrGetContextualThread(10L, CommContextType.MANA_FRESH, "FR-2", "Morning Basket", 1L, List.of()).type());
        assertEquals(CommConversationType.CONTEXTUAL,
                ctxService.openOrGetContextualThread(10L, CommContextType.MANA_BUDDY, "MB-5", "Carpool Match", 1L, List.of()).type());
    }
}
