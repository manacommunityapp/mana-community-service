package com.manacommunity.platform.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.dto.chat.ChatPresenceResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Subscribes to {@value SportsWebSocketRedisConfig#CHAT_PRESENCE_CHANNEL} and forwards
 * presence updates to local STOMP subscribers on {@code /topic/presence/{userId}}.
 */
@Slf4j
@Component
public class ChatPresenceRedisSubscriber implements MessageListener {

    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    public ChatPresenceRedisSubscriber(
            @Lazy @Autowired(required = false) SimpMessagingTemplate messagingTemplate,
            ObjectMapper objectMapper) {
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            ChatPresenceResponse presence = objectMapper.readValue(json, ChatPresenceResponse.class);
            if (presence.userId() == null) {
                log.warn("Discarding malformed chat presence redis message (missing userId): {}", json);
                return;
            }
            if (messagingTemplate != null) {
                messagingTemplate.convertAndSend("/topic/presence/" + presence.userId(), presence);
            }
        } catch (Exception e) {
            log.error("Failed to process redis chat presence event", e);
        }
    }
}
