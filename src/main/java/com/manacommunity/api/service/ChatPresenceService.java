package com.manacommunity.api.service;

import com.manacommunity.api.dto.chat.ChatPresenceResponse;
import com.manacommunity.platform.websocket.ChatPresenceRedisPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WhatsApp-style in-memory Redis presence engine for real-time chat.
 *
 * <ul>
 *   <li>Stores {@code chat:presence:online:{userId}} in Redis with a 30-second TTL,
 *       reset on each 5-second client heartbeat (no SQL writes on heartbeats).</li>
 *   <li>Stores {@code chat:presence:last_seen:{userId}} as the user's last active epoch ms.</li>
 *   <li>Tracks expiry deadlines in {@code chat:presence:expirations} (Redis ZSET) so a
 *       scheduled sweeper detects dead/switched-off phones whose 30s TTL expired and
 *       publishes the offline transition over Pub/Sub to active chat subscribers.</li>
 *   <li>Falls back to an in-memory map when Redis is unavailable.</li>
 * </ul>
 */
@Slf4j
@Service
public class ChatPresenceService {

    public static final String ONLINE_KEY_PREFIX = "chat:presence:online:";
    public static final String LAST_SEEN_KEY_PREFIX = "chat:presence:last_seen:";
    public static final String EXPIRATIONS_ZSET_KEY = "chat:presence:expirations";
    public static final Duration ONLINE_TTL = Duration.ofSeconds(30);
    public static final Duration LAST_SEEN_RETENTION = Duration.ofDays(30);

    private final StringRedisTemplate redisTemplate;
    private final ChatPresenceRedisPublisher presencePublisher;
    private final Clock clock;

    // In-memory fallback when Redis is absent/unavailable
    private final ConcurrentHashMap<Long, Instant> localOnlineUntil = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Instant> localLastSeen = new ConcurrentHashMap<>();

    @Autowired
    public ChatPresenceService(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Autowired(required = false) ChatPresenceRedisPublisher presencePublisher) {
        this(redisTemplate, presencePublisher, Clock.systemUTC());
    }

    public ChatPresenceService(
            StringRedisTemplate redisTemplate,
            ChatPresenceRedisPublisher presencePublisher,
            Clock clock) {
        this.redisTemplate = redisTemplate;
        this.presencePublisher = presencePublisher;
        this.clock = clock;
    }

    /**
     * Records a client heartbeat: refreshes the 30-second online TTL and updates Last Active Time.
     * Publishes an {@code isOnline=true} Pub/Sub event only when transitioning from offline to online.
     */
    public ChatPresenceResponse recordHeartbeat(Long userId) {
        if (userId == null) return null;
        Instant now = clock.instant();
        boolean transitionedOnline = false;

        if (redisTemplate != null) {
            try {
                String onlineKey = ONLINE_KEY_PREFIX + userId;
                String lastSeenKey = LAST_SEEN_KEY_PREFIX + userId;
                Boolean alreadyOnline = redisTemplate.hasKey(onlineKey);

                redisTemplate.opsForValue().set(onlineKey, "1", ONLINE_TTL);
                redisTemplate.opsForValue().set(lastSeenKey, String.valueOf(now.toEpochMilli()), LAST_SEEN_RETENTION);
                redisTemplate.opsForZSet().add(
                        EXPIRATIONS_ZSET_KEY,
                        String.valueOf(userId),
                        (double) (now.toEpochMilli() + ONLINE_TTL.toMillis())
                );
                transitionedOnline = !Boolean.TRUE.equals(alreadyOnline);
                ChatPresenceResponse response = new ChatPresenceResponse(userId, true, now);
                if (transitionedOnline && presencePublisher != null) {
                    presencePublisher.publishPresence(response);
                }
                return response;
            } catch (Exception e) {
                log.debug("Redis unavailable for chat presence heartbeat userId={}, using local fallback: {}",
                        userId, e.getMessage());
            }
        }

        Instant prevExpiry = localOnlineUntil.put(userId, now.plus(ONLINE_TTL));
        localLastSeen.put(userId, now);
        transitionedOnline = prevExpiry == null || !prevExpiry.isAfter(now);
        ChatPresenceResponse response = new ChatPresenceResponse(userId, true, now);
        if (transitionedOnline && presencePublisher != null) {
            presencePublisher.publishPresence(response);
        }
        return response;
    }

    /**
     * Immediately marks a user offline (e.g., clean STOMP disconnect with zero remaining sessions)
     * and publishes the offline transition with the user's last seen timestamp.
     */
    public ChatPresenceResponse markOffline(Long userId) {
        if (userId == null) return null;
        Instant now = clock.instant();

        if (redisTemplate != null) {
            try {
                String onlineKey = ONLINE_KEY_PREFIX + userId;
                String lastSeenKey = LAST_SEEN_KEY_PREFIX + userId;
                Boolean wasOnline = redisTemplate.hasKey(onlineKey);
                redisTemplate.delete(onlineKey);
                redisTemplate.opsForZSet().remove(EXPIRATIONS_ZSET_KEY, String.valueOf(userId));
                Instant lastSeen = parseInstant(redisTemplate.opsForValue().get(lastSeenKey));
                if (lastSeen == null) {
                    lastSeen = now;
                    redisTemplate.opsForValue().set(lastSeenKey, String.valueOf(lastSeen.toEpochMilli()), LAST_SEEN_RETENTION);
                }
                ChatPresenceResponse response = new ChatPresenceResponse(userId, false, lastSeen);
                if (Boolean.TRUE.equals(wasOnline) && presencePublisher != null) {
                    presencePublisher.publishPresence(response);
                }
                return response;
            } catch (Exception e) {
                log.debug("Redis unavailable for markOffline userId={}, using local fallback: {}",
                        userId, e.getMessage());
            }
        }

        Instant prevExpiry = localOnlineUntil.remove(userId);
        Instant lastSeen = localLastSeen.computeIfAbsent(userId, id -> now);
        ChatPresenceResponse response = new ChatPresenceResponse(userId, false, lastSeen);
        if (prevExpiry != null && prevExpiry.isAfter(now) && presencePublisher != null) {
            presencePublisher.publishPresence(response);
        }
        return response;
    }

    /**
     * Sweeps users whose 30-second online TTL expired without new heartbeats (e.g. phone battery died)
     * and publishes their offline + lastSeenAt transition to subscribers.
     */
    @Scheduled(fixedDelay = 10_000)
    public int sweepExpiredPresence() {
        Instant now = clock.instant();
        int expiredCount = 0;

        if (redisTemplate != null) {
            try {
                Set<String> candidates = redisTemplate.opsForZSet()
                        .rangeByScore(EXPIRATIONS_ZSET_KEY, 0, (double) now.toEpochMilli());
                if (candidates == null || candidates.isEmpty()) {
                    return 0;
                }
                for (String rawUserId : candidates) {
                    Long userId;
                    try {
                        userId = Long.parseLong(rawUserId);
                    } catch (NumberFormatException ignored) {
                        redisTemplate.opsForZSet().remove(EXPIRATIONS_ZSET_KEY, rawUserId);
                        continue;
                    }
                    // Verify the TTL key is actually gone (another heartbeat may have refreshed it).
                    if (Boolean.TRUE.equals(redisTemplate.hasKey(ONLINE_KEY_PREFIX + userId))) {
                        continue;
                    }
                    redisTemplate.opsForZSet().remove(EXPIRATIONS_ZSET_KEY, rawUserId);
                    Instant lastSeen = parseInstant(redisTemplate.opsForValue().get(LAST_SEEN_KEY_PREFIX + userId));
                    if (presencePublisher != null) {
                        presencePublisher.publishPresence(new ChatPresenceResponse(userId, false, lastSeen));
                    }
                    expiredCount++;
                }
                return expiredCount;
            } catch (Exception e) {
                log.debug("Redis unavailable during presence expiration sweep: {}", e.getMessage());
            }
        }

        for (Map.Entry<Long, Instant> entry : localOnlineUntil.entrySet()) {
            if (!entry.getValue().isAfter(now)) {
                if (localOnlineUntil.remove(entry.getKey(), entry.getValue())) {
                    Instant lastSeen = localLastSeen.get(entry.getKey());
                    if (presencePublisher != null) {
                        presencePublisher.publishPresence(new ChatPresenceResponse(entry.getKey(), false, lastSeen));
                    }
                    expiredCount++;
                }
            }
        }
        return expiredCount;
    }

    public ChatPresenceResponse getPresence(Long userId) {
        if (userId == null) return new ChatPresenceResponse(null, false, null);
        return getPresenceMap(List.of(userId)).getOrDefault(
                userId, new ChatPresenceResponse(userId, false, null));
    }

    public Map<Long, ChatPresenceResponse> getPresenceMap(Collection<Long> userIds) {
        Map<Long, ChatPresenceResponse> result = new LinkedHashMap<>();
        if (userIds == null || userIds.isEmpty()) return result;

        List<Long> distinctIds = new ArrayList<>();
        for (Long id : userIds) {
            if (id != null && !result.containsKey(id)) {
                result.put(id, new ChatPresenceResponse(id, false, null));
                distinctIds.add(id);
            }
        }
        if (distinctIds.isEmpty()) return result;

        if (redisTemplate != null) {
            try {
                List<String> onlineKeys = new ArrayList<>(distinctIds.size());
                List<String> lastSeenKeys = new ArrayList<>(distinctIds.size());
                for (Long id : distinctIds) {
                    onlineKeys.add(ONLINE_KEY_PREFIX + id);
                    lastSeenKeys.add(LAST_SEEN_KEY_PREFIX + id);
                }
                List<String> onlineVals = redisTemplate.opsForValue().multiGet(onlineKeys);
                List<String> lastSeenVals = redisTemplate.opsForValue().multiGet(lastSeenKeys);
                for (int i = 0; i < distinctIds.size(); i++) {
                    Long id = distinctIds.get(i);
                    boolean online = onlineVals != null && i < onlineVals.size() && onlineVals.get(i) != null;
                    Instant lastSeen = (lastSeenVals != null && i < lastSeenVals.size())
                            ? parseInstant(lastSeenVals.get(i))
                            : null;
                    result.put(id, new ChatPresenceResponse(id, online, lastSeen));
                }
                return result;
            } catch (Exception e) {
                log.debug("Redis unavailable for getPresenceMap, using local fallback: {}", e.getMessage());
            }
        }

        Instant now = clock.instant();
        for (Long id : distinctIds) {
            Instant expiry = localOnlineUntil.get(id);
            boolean online = expiry != null && expiry.isAfter(now);
            result.put(id, new ChatPresenceResponse(id, online, localLastSeen.get(id)));
        }
        return result;
    }

    private static Instant parseInstant(String rawEpochMs) {
        if (rawEpochMs == null || rawEpochMs.isBlank()) return null;
        try {
            return Instant.ofEpochMilli(Long.parseLong(rawEpochMs.trim()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
