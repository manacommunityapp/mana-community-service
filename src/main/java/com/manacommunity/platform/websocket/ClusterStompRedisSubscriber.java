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

import static com.manacommunity.platform.websocket.ClusterStompRedisPublisher.KIND_USER;

/**
 * Subscribes to {@value SportsWebSocketRedisConfig#STOMP_BROADCAST_CHANNEL} and forwards
 * cluster-wide STOMP topic and user-queue frames to this node's locally connected WebSocket clients.
 */
@Slf4j
@Component
public class ClusterStompRedisSubscriber implements MessageListener {

    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    public ClusterStompRedisSubscriber(
            @Lazy @Autowired(required = false) SimpMessagingTemplate messagingTemplate,
            ObjectMapper objectMapper) {
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        if (messagingTemplate == null) return;
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            JsonNode root = objectMapper.readTree(json);
            if (!root.hasNonNull("destination") || !root.has("payload")) {
                log.warn("Discarding malformed cluster STOMP redis message: {}", json);
                return;
            }
            String kind = root.hasNonNull("kind") ? root.get("kind").asText() : ClusterStompRedisPublisher.KIND_TOPIC;
            String destination = root.get("destination").asText();
            JsonNode payload = root.get("payload");

            if (KIND_USER.equals(kind) && root.hasNonNull("user")) {
                messagingTemplate.convertAndSendToUser(root.get("user").asText(), destination, payload);
            } else {
                messagingTemplate.convertAndSend(destination, payload);
            }
        } catch (Exception e) {
            log.error("Failed to process cluster STOMP redis broadcast", e);
        }
    }
}
