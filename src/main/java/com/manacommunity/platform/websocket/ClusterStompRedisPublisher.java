package com.manacommunity.platform.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import static com.manacommunity.platform.websocket.SportsWebSocketRedisConfig.STOMP_BROADCAST_CHANNEL;

/**
 * General-purpose multi-instance STOMP Redis Pub/Sub bridge for topics and user-scoped queues
 * (notifications, SOS/emergency, gate hardware, social groups, AGM, helpdesk, etc.).
 *
 * <p>When an external STOMP broker relay ({@code app.websocket.relay.enabled=true}) is configured
 * or Redis is unavailable, messages are sent directly through {@link SimpMessagingTemplate}.</p>
 */
@Slf4j
@Component
public class ClusterStompRedisPublisher {

    public static final String KIND_TOPIC = "TOPIC";
    public static final String KIND_USER = "USER";

    public record ClusterStompEnvelope(String kind, String user, String destination, Object payload) {}

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate localMessagingTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.websocket.relay.enabled:false}")
    private boolean relayEnabled = false;

    public ClusterStompRedisPublisher(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Lazy @Autowired(required = false) SimpMessagingTemplate localMessagingTemplate,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.localMessagingTemplate = localMessagingTemplate;
        this.objectMapper = objectMapper;
    }

    public void publishTopic(String destination, Object payload) {
        if (destination == null || payload == null) return;
        if (!relayEnabled && publishToRedis(new ClusterStompEnvelope(KIND_TOPIC, null, destination, payload))) {
            return;
        }
        if (localMessagingTemplate != null) {
            localMessagingTemplate.convertAndSend(destination, payload);
        }
    }

    public void publishToUser(String user, String destination, Object payload) {
        if (user == null || destination == null || payload == null) return;
        if (!relayEnabled && publishToRedis(new ClusterStompEnvelope(KIND_USER, user, destination, payload))) {
            return;
        }
        if (localMessagingTemplate != null) {
            localMessagingTemplate.convertAndSendToUser(user, destination, payload);
        }
    }

    private boolean publishToRedis(ClusterStompEnvelope envelope) {
        if (redisTemplate == null) {
            return false;
        }
        try {
            String json = objectMapper.writeValueAsString(envelope);
            redisTemplate.convertAndSend(STOMP_BROADCAST_CHANNEL, json);
            return true;
        } catch (Exception e) {
            log.warn("Redis STOMP publish failed for {} destination={}, falling back to local broker: {}",
                    envelope.kind(), envelope.destination(), e.getMessage());
            return false;
        }
    }
}
