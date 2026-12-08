package com.manacommunity.platform.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import static com.manacommunity.platform.websocket.SportsWebSocketRedisConfig.CHAT_EVENTS_CHANNEL;

/**
 * Publishes real-time chat events (messages, typing indicators, conversation list updates)
 * to Redis Pub/Sub channel {@value SportsWebSocketRedisConfig#CHAT_EVENTS_CHANNEL} so
 * multi-instance Spring Boot deployments deliver frames across all nodes.
 * Falls back to local {@link SimpMessagingTemplate} when Redis is unavailable.
 */
@Slf4j
@Component
public class ChatEventRedisPublisher {

    public record ChatRedisEnvelope(String destination, Object payload) {}

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate localMessagingTemplate;
    private final ObjectMapper objectMapper;

    public ChatEventRedisPublisher(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Lazy @Autowired(required = false) SimpMessagingTemplate localMessagingTemplate,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.localMessagingTemplate = localMessagingTemplate;
        this.objectMapper = objectMapper;
    }

    public void publish(String destination, Object payload) {
        if (destination == null || payload == null) return;
        try {
            if (redisTemplate != null) {
                String json = objectMapper.writeValueAsString(new ChatRedisEnvelope(destination, payload));
                redisTemplate.convertAndSend(CHAT_EVENTS_CHANNEL, json);
                return;
            }
        } catch (Exception e) {
            log.warn("Redis publish failed for chat event destination={}, falling back to local STOMP: {}",
                    destination, e.getMessage());
        }

        if (localMessagingTemplate != null) {
            localMessagingTemplate.convertAndSend(destination, payload);
        }
    }
}
