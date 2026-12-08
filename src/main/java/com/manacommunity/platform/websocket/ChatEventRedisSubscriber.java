package com.manacommunity.platform.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Subscribes to {@value SportsWebSocketRedisConfig#CHAT_EVENTS_CHANNEL} and forwards
 * chat messages, typing indicators, and conversation-list events to local STOMP subscribers.
 */
@Slf4j
@Component
public class ChatEventRedisSubscriber implements MessageListener {

    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    public ChatEventRedisSubscriber(
            @Lazy @Autowired(required = false) SimpMessagingTemplate messagingTemplate,
            ObjectMapper objectMapper) {
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            JsonNode root = objectMapper.readTree(json);
            if (!root.hasNonNull("destination") || !root.has("payload")) {
                log.warn("Discarding malformed chat redis event: {}", json);
                return;
            }
            String destination = root.get("destination").asText();
            JsonNode payload = root.get("payload");
            if (messagingTemplate != null) {
                messagingTemplate.convertAndSend(destination, payload);
            }
        } catch (Exception e) {
            log.error("Failed to process redis chat event", e);
        }
    }
}
