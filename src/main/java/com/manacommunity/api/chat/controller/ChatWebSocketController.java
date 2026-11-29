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
    public void sendMessage(@DestinationVariable Long conversationId, @Payload SendMessagePayload payload) {
        chatService.sendMessage(conversationId, payload.senderId(), payload.messageType(), payload.content(), payload.replyToMessageId());
    }
    @MessageMapping("/chat/read")
    public void markRead(@Payload ReadPayload payload) {
        chatService.markRead(payload.messageId(), payload.userId());
    }
}
