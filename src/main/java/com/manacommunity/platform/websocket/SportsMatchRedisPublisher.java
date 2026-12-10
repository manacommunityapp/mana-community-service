package com.manacommunity.platform.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.resilience.RedisResilienceGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import static com.manacommunity.platform.websocket.SportsWebSocketRedisConfig.MATCH_EVENTS_CHANNEL;

@Slf4j
@Component
public class SportsMatchRedisPublisher {

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate localMessagingTemplate;
    private final ObjectMapper objectMapper;
    private final RedisResilienceGuard resilienceGuard;

    public SportsMatchRedisPublisher(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            SimpMessagingTemplate localMessagingTemplate,
            ObjectMapper objectMapper) {
        this(redisTemplate, localMessagingTemplate, objectMapper, null);
    }

    @Autowired
    public SportsMatchRedisPublisher(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            SimpMessagingTemplate localMessagingTemplate,
            ObjectMapper objectMapper,
            @Autowired(required = false) RedisResilienceGuard resilienceGuard) {
        this.redisTemplate = redisTemplate;
        this.localMessagingTemplate = localMessagingTemplate;
        this.objectMapper = objectMapper;
        this.resilienceGuard = resilienceGuard != null ? resilienceGuard : new RedisResilienceGuard();
    }

    public void publishEvent(Object eventPayload, Long matchId) {
        if (redisTemplate != null && !resilienceGuard.isCircuitOpen()) {
            try {
                String json = objectMapper.writeValueAsString(eventPayload);
                RedisResilienceGuard.RedisCallResult<Boolean> res = resilienceGuard.executeRedisWithStatus(() -> {
                    redisTemplate.convertAndSend(MATCH_EVENTS_CHANNEL, json);
                    return Boolean.TRUE;
                });
                if (res.available()) {
                    log.debug("Published match event to Redis channel {}: matchId={}", MATCH_EVENTS_CHANNEL, matchId);
                    return;
                }
            } catch (Exception e) {
                log.warn("Redis publish failed, falling back to local STOMP broadcast for matchId={}: {}", matchId, e.getMessage());
            }
        }

        // Fallback: local in-memory broadcast (skipped Redis in 0ms if circuit OPEN)
        broadcastLocal(eventPayload, matchId);
    }

    /**
     * Strict publish path used by the transactional outbox relay.
     * Broadcasts locally on failure to preserve single-node responsiveness,
     * while propagating an exception so the outbox remains PENDING/FAILED for retry.
     */
    public void publishSerializedStrict(String json, Long matchId) {
        if (json == null || json.isBlank()) {
            return;
        }
        if (redisTemplate != null) {
            RedisResilienceGuard.RedisCallResult<Boolean> res = resilienceGuard.executeRedisWithStatus(() -> {
                redisTemplate.convertAndSend(MATCH_EVENTS_CHANNEL, json);
                return Boolean.TRUE;
            });
            if (res.available()) {
                log.debug("Published outbox event to Redis channel {}: matchId={}", MATCH_EVENTS_CHANNEL, matchId);
                return;
            }
            Object parsedFallback = parseJsonSafely(json);
            broadcastLocal(parsedFallback, matchId);
            RuntimeException err = res.error();
            String causeMsg = (err != null && err.getMessage() != null && !err.getMessage().isBlank())
                    ? err.getMessage()
                    : "circuit OPEN";
            throw new IllegalStateException("Redis Pub/Sub delivery failed: " + causeMsg, err);
        }

        broadcastLocal(parseJsonSafely(json), matchId);
    }

    private Object parseJsonSafely(String json) {
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception e) {
            return json;
        }
    }

    private void broadcastLocal(Object eventPayload, Long matchId) {
        if (matchId != null) {
            localMessagingTemplate.convertAndSend("/topic/matches/" + matchId + "/live", eventPayload);
            localMessagingTemplate.convertAndSend("/topic/match/" + matchId + "/state", eventPayload);
            localMessagingTemplate.convertAndSend("/topic/match/" + matchId + "/generic-state", eventPayload);
        }
    }
}
