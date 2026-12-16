package com.manacommunity.api.chat.controller;
import com.manacommunity.api.chat.entity.ChatMessage;
import com.manacommunity.api.chat.enums.MessageType;
import com.manacommunity.api.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;
@Controller
@RequiredArgsConstructor
public class ChatWebSocketController {
    private final ChatService chatService;
    public record SendMessagePayload(Long senderId, MessageType messageType, String content, Long replyToMessageId) {}
    public record ReadPayload(Long messageId, Long userId) {}
    @MessageMapping("/chat/{conversationId}/send")
    public void sendMessage(@DestinationVariable Long conversationId, @Payload SendMessagePayload payload, java.security.Principal principal) {
        Long actorId = resolveAuthenticatedUserId(principal);
        if (payload != null && payload.senderId() != null && !payload.senderId().equals(actorId)) {
            throw new org.springframework.security.access.AccessDeniedException("Cannot spoof senderId in WebSocket frame");
        }
        chatService.sendMessage(conversationId, actorId, payload.messageType(), payload.content(), payload.replyToMessageId());
    }

    @MessageMapping("/chat/read")
    public void markRead(@Payload ReadPayload payload, java.security.Principal principal) {
        Long actorId = resolveAuthenticatedUserId(principal);
        if (payload != null && payload.userId() != null && !payload.userId().equals(actorId)) {
            throw new org.springframework.security.access.AccessDeniedException("Cannot spoof userId in WebSocket frame");
        }
        chatService.markRead(payload.messageId(), actorId);
    }

    private static Long resolveAuthenticatedUserId(java.security.Principal principal) {
        if (principal instanceof org.springframework.security.core.Authentication auth
                && auth.getPrincipal() instanceof com.manacommunity.api.user.security.UserPrincipal up) {
            return up.getId();
        }
        throw new org.springframework.security.access.AccessDeniedException("Authenticated WebSocket Principal required");
    }
}
