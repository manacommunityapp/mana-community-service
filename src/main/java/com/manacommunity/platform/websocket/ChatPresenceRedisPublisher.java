package com.manacommunity.platform.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.dto.chat.ChatPresenceResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import static com.manacommunity.platform.websocket.SportsWebSocketRedisConfig.CHAT_PRESENCE_CHANNEL;

/**
 * Publishes user presence transitions (online / offline + lastSeenAt) to Redis Pub/Sub
 * channel {@value SportsWebSocketRedisConfig#CHAT_PRESENCE_CHANNEL} so all backend nodes
 * push updates to clients subscribed to {@code /topic/presence/{userId}}.
 * Falls back to local STOMP broadcast when Redis is unavailable.
 */
@Slf4j
@Component
public class ChatPresenceRedisPublisher {

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate localMessagingTemplate;
    private final ObjectMapper objectMapper;

    public ChatPresenceRedisPublisher(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Lazy @Autowired(required = false) SimpMessagingTemplate localMessagingTemplate,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.localMessagingTemplate = localMessagingTemplate;
        this.objectMapper = objectMapper;
    }

    public void publishPresence(ChatPresenceResponse presence) {
        if (presence == null || presence.userId() == null) return;
        try {
            if (redisTemplate != null) {
                String json = objectMapper.writeValueAsString(presence);
                redisTemplate.convertAndSend(CHAT_PRESENCE_CHANNEL, json);
                log.debug("Published chat presence transition to Redis: userId={} online={}",
                        presence.userId(), presence.isOnline());
                return;
            }
        } catch (Exception e) {
            log.warn("Redis publish failed for chat presence userId={}, falling back to local STOMP: {}",
                    presence.userId(), e.getMessage());
        }

        if (localMessagingTemplate != null) {
            localMessagingTemplate.convertAndSend("/topic/presence/" + presence.userId(), presence);
        }
    }
}
