package com.manacommunity.platform.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import static com.manacommunity.platform.websocket.SportsWebSocketRedisConfig.VISITOR_DECISIONS_CHANNEL;

/**
 * Publishes visitor pass approval / walk-in status updates to the Redis Pub/Sub channel
 * {@value SportsWebSocketRedisConfig#VISITOR_DECISIONS_CHANNEL} so guard consoles connected
 * to any JVM replica receive instant STOMP updates on {@code /topic/community.{id}.visitors}.
 *
 * <p>Falls back to a direct local STOMP broadcast when Redis is unavailable.</p>
 */
@Slf4j
@Component
public class VisitorDecisionRedisPublisher {

    public record VisitorDecisionRedisMessage(Long communityId, Object payload) {}

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate localMessagingTemplate;
    private final ObjectMapper objectMapper;

    public VisitorDecisionRedisPublisher(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Autowired(required = false) SimpMessagingTemplate localMessagingTemplate,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.localMessagingTemplate = localMessagingTemplate;
        this.objectMapper = objectMapper;
    }

    public void publishDecision(Long communityId, Object payload) {
        if (communityId == null) return;
        try {
            if (redisTemplate != null) {
                VisitorDecisionRedisMessage message = new VisitorDecisionRedisMessage(communityId, payload);
                String json = objectMapper.writeValueAsString(message);
                redisTemplate.convertAndSend(VISITOR_DECISIONS_CHANNEL, json);
                log.debug("Published visitor decision to Redis channel {}: communityId={}",
                        VISITOR_DECISIONS_CHANNEL, communityId);
                return;
            }
        } catch (Exception e) {
            log.warn("Redis publish failed for visitor decision communityId={}, falling back to local STOMP: {}",
                    communityId, e.getMessage());
        }

        if (localMessagingTemplate != null) {
            localMessagingTemplate.convertAndSend("/topic/community." + communityId + ".visitors", payload);
        }
    }
}
