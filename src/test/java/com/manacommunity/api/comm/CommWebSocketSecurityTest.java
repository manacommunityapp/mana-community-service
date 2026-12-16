package com.manacommunity.api.comm;

import com.manacommunity.api.chat.controller.ChatWebSocketController;
import com.manacommunity.api.chat.enums.MessageType;
import com.manacommunity.api.chat.service.ChatService;
import com.manacommunity.api.comm.service.CommRedisStateService;
import com.manacommunity.api.repository.ConversationParticipantRepository;
import com.manacommunity.api.security.StompSubscriptionInterceptor;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocket Spoofing & Topic Subscription Security Tests")
class CommWebSocketSecurityTest {

    @Mock private ChatService legacyChatService;
    @Mock private AppUserRepository userRepository;
    @Mock private ConversationParticipantRepository participantRepository;
    @Mock private CommRedisStateService commRedisStateService;
    @Mock private MessageChannel channel;

    @Test
    @DisplayName("Legacy ChatWebSocketController blocks spoofed senderId and missing Principal")
    void blocksSpoofedSenderIdOnLegacyWs() {
        ChatWebSocketController controller = new ChatWebSocketController(legacyChatService);
        var payload = new ChatWebSocketController.SendMessagePayload(999L, MessageType.TEXT, "Spoofed", null);

        assertThrows(AccessDeniedException.class, () -> controller.sendMessage(1L, payload, null));

        UserPrincipal up = new UserPrincipal(10L, "alice@mana.test", "", List.of());
        var auth = new UsernamePasswordAuthenticationToken(up, null, up.getAuthorities());
        assertThrows(AccessDeniedException.class, () -> controller.sendMessage(1L, payload, auth));

        var validPayload = new ChatWebSocketController.SendMessagePayload(null, MessageType.TEXT, "Legit", null);
        controller.sendMessage(1L, validPayload, auth);
        verify(legacyChatService).sendMessage(1L, 10L, MessageType.TEXT, "Legit", null);
    }

    @Test
    @DisplayName("StompSubscriptionInterceptor enforces /topic/comm/conversation and /topic/comm/user access")
    void authorizesCommTopicsByMembershipAndUser() {
        StompSubscriptionInterceptor interceptor = new StompSubscriptionInterceptor(
                userRepository, participantRepository, null, null, null, null);
        ReflectionTestUtils.setField(interceptor, "commRedisStateService", commRedisStateService);

        AppUser alice = AppUser.builder().id(10L).email("alice@mana.test").fullName("Alice").isActive(true).build();
        lenient().when(userRepository.findByEmail(anyString())).thenReturn(Optional.of(alice));
        lenient().when(userRepository.findByEmailIgnoreCase(anyString())).thenReturn(Optional.of(alice));
        lenient().when(userRepository.findById(10L)).thenReturn(Optional.of(alice));

        var auth = new UsernamePasswordAuthenticationToken("10", null, List.of());
        UUID convUuid = UUID.randomUUID();

        // /topic/comm/user/10 -> allowed; /topic/comm/user/20 -> denied (preSend returns null)
        Message<?> ownUserSub = stompSubscribe("/topic/comm/user/10", auth, 10L);
        Message<?> res = interceptor.preSend(ownUserSub, channel);
        assertNotNull(res, "Invocations: " + mockingDetails(userRepository).getInvocations()
                + ", user in header: " + StompHeaderAccessor.wrap(ownUserSub).getUser());

        Message<?> otherUserSub = stompSubscribe("/topic/comm/user/20", auth, 10L);
        assertNull(interceptor.preSend(otherUserSub, channel));

        // /topic/comm/conversation/{uuid} -> depends on CommRedisStateService.isActiveMember
        when(commRedisStateService.isActiveMember(convUuid, 10L)).thenReturn(true);
        Message<?> allowedConvSub = stompSubscribe("/topic/comm/conversation/" + convUuid, auth, 10L);
        assertNotNull(interceptor.preSend(allowedConvSub, channel));

        UUID foreignConv = UUID.randomUUID();
        when(commRedisStateService.isActiveMember(foreignConv, 10L)).thenReturn(false);
        Message<?> deniedConvSub = stompSubscribe("/topic/comm/conversation/" + foreignConv, auth, 10L);
        assertNull(interceptor.preSend(deniedConvSub, channel));
    }

    private Message<?> stompSubscribe(String destination, UsernamePasswordAuthenticationToken auth, Long userId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setUser(auth);
        accessor.setSubscriptionId("sub-1");
        accessor.setSessionAttributes(new java.util.HashMap<>(java.util.Map.of("userId", userId)));
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
