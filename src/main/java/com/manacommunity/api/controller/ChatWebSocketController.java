package com.manacommunity.api.controller;

import com.manacommunity.api.dto.chat.ChatMessageResponse;
import com.manacommunity.api.dto.chat.SendMessageRequest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.service.ChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import java.security.Principal;

/**
 * STOMP handler for real-time chat messages, typing indicators, and presence heartbeats.
 * Client sends to:
 * <ul>
 *   <li>{@code /app/chat/conversations/{conversationId}/send}</li>
 *   <li>{@code /app/chat/typing}</li>
 *   <li>{@code /app/chat/presence/heartbeat}</li>
 * </ul>
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatWebSocketController {

    private final ChatService chatService;
    private final AppUserRepository appUserRepository;

    public record TypingRequest(Long conversationId, boolean typing) {}

    @MessageMapping("/chat/conversations/{conversationId}/send")
    public void sendMessage(
            @DestinationVariable Long conversationId,
            @Payload SendMessageRequest request,
            Principal principal) {

        Long userId = requireUserId(principal);
        AppUser sender = appUserRepository.findById(userId)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("User not found"));

        chatService.sendMessage(sender, conversationId, request.content());
        log.debug("STOMP chat message sent conversationId={} senderId={}", conversationId, userId);
    }

    @MessageMapping("/chat/typing")
    public void typing(@Payload TypingRequest request, Principal principal) {
        Long userId = requireUserId(principal);
        if (request == null || request.conversationId() == null) return;
        chatService.sendTyping(userId, request.conversationId(), request.typing());
    }

    @MessageMapping("/chat/presence/heartbeat")
    public void heartbeat(Principal principal) {
        Long userId = requireUserId(principal);
        chatService.recordHeartbeat(userId);
    }

    private Long requireUserId(Principal principal) {
        if (principal == null) {
            throw new org.springframework.security.access.AccessDeniedException("Authentication required");
        }
        return Long.parseLong(principal.getName());
    }
}
