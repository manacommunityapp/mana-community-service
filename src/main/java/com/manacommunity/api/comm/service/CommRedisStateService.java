package com.manacommunity.api.comm.service;

import com.manacommunity.api.comm.entity.CommConversationMember;
import com.manacommunity.api.comm.repository.CommConversationMemberRepository;
import com.manacommunity.api.dto.chat.ChatPresenceResponse;
import com.manacommunity.api.service.ChatPresenceService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Redis state layer for the unified communication platform.
 * Manages device viewing state, typing indicators, membership cache,
 * unread counters, presence delegation, and sliding rate limits with
 * graceful local fallback when Redis is unavailable (e.g., tests or degraded nodes).
 */
@Slf4j
@Service
public class CommRedisStateService {

    private static final String DEVICE_KEY_PREFIX = "chat:device:";
    private static final String TYPING_KEY_PREFIX = "comm:typing:";
    private static final String MEMBERS_KEY_PREFIX = "comm:members:";
    private static final String UNREAD_KEY_PREFIX = "comm:unread:";
    private static final String RATE_LIMIT_PREFIX = "comm:rl:";

    private static final Duration DEVICE_TTL = Duration.ofSeconds(35);
    private static final Duration TYPING_TTL = Duration.ofSeconds(6);
    private static final Duration MEMBERS_TTL = Duration.ofSeconds(120);
    private static final Duration UNREAD_TTL = Duration.ofDays(7);

    private final StringRedisTemplate redisTemplate;
    private final ChatPresenceService presenceService;
    private final CommConversationMemberRepository memberRepository;

    // Local fallbacks when Redis is absent or down
    private final ConcurrentHashMap<String, DeviceStateEntry> localDeviceStates = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Map<Long, Instant>> localTyping = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Set<Long>> localMembershipCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> localUnread = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RateWindow> localRateWindows = new ConcurrentHashMap<>();

    private record DeviceStateEntry(UUID viewingConversationId, Instant expiresAt) {}
    private record RateWindow(long count, Instant expiresAt) {}

    public CommRedisStateService(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Autowired(required = false) ChatPresenceService presenceService,
            CommConversationMemberRepository memberRepository) {
        this.redisTemplate = redisTemplate;
        this.presenceService = presenceService;
        this.memberRepository = memberRepository;
    }

    public void recordDeviceHeartbeat(Long userId, String deviceId, UUID viewingConversationId) {
        if (userId == null) return;
        if (presenceService != null) {
            presenceService.recordHeartbeat(userId);
        }
        String normalizedDevice = (deviceId == null || deviceId.isBlank()) ? "default" : deviceId.trim();
        String key = DEVICE_KEY_PREFIX + userId + ":" + normalizedDevice;
        String val = viewingConversationId != null ? viewingConversationId.toString() : "IDLE";

        if (redisTemplate != null) {
            try {
                redisTemplate.opsForValue().set(key, val, DEVICE_TTL);
                return;
            } catch (Exception e) {
                log.debug("Redis device heartbeat fallback for user {}: {}", userId, e.getMessage());
            }
        }
        localDeviceStates.put(key, new DeviceStateEntry(viewingConversationId, Instant.now().plus(DEVICE_TTL)));
    }

    public void clearDeviceHeartbeat(Long userId, String deviceId) {
        if (userId == null) return;
        String normalizedDevice = (deviceId == null || deviceId.isBlank()) ? "default" : deviceId.trim();
        String key = DEVICE_KEY_PREFIX + userId + ":" + normalizedDevice;
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(key);
            } catch (Exception e) {
                log.debug("Redis clearDeviceHeartbeat ignored: {}", e.getMessage());
            }
        }
        localDeviceStates.remove(key);
    }

    public boolean isUserActivelyViewingConversation(Long userId, UUID conversationId) {
        if (userId == null || conversationId == null) return false;
        String prefix = DEVICE_KEY_PREFIX + userId + ":";
        String target = conversationId.toString();

        if (redisTemplate != null) {
            try (Cursor<String> cursor = redisTemplate.scan(ScanOptions.scanOptions().match(prefix + "*").count(20).build())) {
                while (cursor.hasNext()) {
                    String k = cursor.next();
                    String val = redisTemplate.opsForValue().get(k);
                    if (target.equals(val)) {
                        return true;
                    }
                }
                return false;
            } catch (Exception e) {
                log.debug("Redis scan viewing fallback: {}", e.getMessage());
            }
        }

        Instant now = Instant.now();
        return localDeviceStates.entrySet().stream()
                .filter(e -> e.getKey().startsWith(prefix))
                .anyMatch(e -> e.getValue().expiresAt().isAfter(now)
                        && conversationId.equals(e.getValue().viewingConversationId()));
    }

    public long countActiveDeviceConnections() {
        if (redisTemplate != null) {
            long count = 0;
            try (Cursor<String> cursor = redisTemplate.scan(ScanOptions.scanOptions().match(DEVICE_KEY_PREFIX + "*").count(200).build())) {
                while (cursor.hasNext()) {
                    cursor.next();
                    count++;
                }
                if (count > 0) return count;
            } catch (Exception e) {
                log.debug("Redis countActiveDeviceConnections fallback: {}", e.getMessage());
            }
        }
        Instant now = Instant.now();
        return localDeviceStates.values().stream().filter(d -> d.expiresAt().isAfter(now)).count();
    }

    public void setTyping(UUID conversationId, Long userId, boolean typing) {
        if (conversationId == null || userId == null) return;
        String key = TYPING_KEY_PREFIX + conversationId + ":" + userId;
        if (redisTemplate != null) {
            try {
                if (typing) {
                    redisTemplate.opsForValue().set(key, "1", TYPING_TTL);
                } else {
                    redisTemplate.delete(key);
                }
                return;
            } catch (Exception e) {
                log.debug("Redis typing fallback: {}", e.getMessage());
            }
        }
        localTyping.computeIfAbsent(conversationId, ignored -> new ConcurrentHashMap<>());
        if (typing) {
            localTyping.get(conversationId).put(userId, Instant.now().plus(TYPING_TTL));
        } else {
            localTyping.get(conversationId).remove(userId);
        }
    }

    public Set<Long> getMemberUserIds(UUID conversationId) {
        if (conversationId == null) return Set.of();
        String key = MEMBERS_KEY_PREFIX + conversationId;
        if (redisTemplate != null) {
            try {
                Set<String> cached = redisTemplate.opsForSet().members(key);
                if (cached != null && !cached.isEmpty()) {
                    return cached.stream().map(Long::valueOf).collect(Collectors.toSet());
                }
            } catch (Exception e) {
                log.debug("Redis member read fallback: {}", e.getMessage());
            }
        } else {
            Set<Long> local = localMembershipCache.get(conversationId);
            if (local != null && !local.isEmpty()) {
                return Set.copyOf(local);
            }
        }

        List<CommConversationMember> members = memberRepository.findByConversationIdAndIsActiveTrue(conversationId);
        Set<Long> userIds = members.stream().map(CommConversationMember::getUserId).collect(Collectors.toSet());
        if (!userIds.isEmpty()) {
            cacheMembers(conversationId, userIds);
        }
        return userIds;
    }

    public boolean isActiveMember(UUID conversationId, Long userId) {
        if (conversationId == null || userId == null) return false;
        Set<Long> cachedIds = getMemberUserIds(conversationId);
        if (cachedIds.contains(userId)) {
            return true;
        }
        boolean exists = memberRepository.findByConversationIdAndUserId(conversationId, userId)
                .map(CommConversationMember::getIsActive)
                .orElse(false);
        if (exists) {
            evictMembershipCache(conversationId);
        }
        return exists;
    }

    public void cacheMembers(UUID conversationId, Collection<Long> userIds) {
        if (conversationId == null || userIds == null || userIds.isEmpty()) return;
        String key = MEMBERS_KEY_PREFIX + conversationId;
        if (redisTemplate != null) {
            try {
                String[] values = userIds.stream().map(String::valueOf).toArray(String[]::new);
                redisTemplate.delete(key);
                redisTemplate.opsForSet().add(key, values);
                redisTemplate.expire(key, MEMBERS_TTL);
                return;
            } catch (Exception e) {
                log.debug("Redis member write fallback: {}", e.getMessage());
            }
        }
        localMembershipCache.put(conversationId, ConcurrentHashMap.newKeySet());
        localMembershipCache.get(conversationId).addAll(userIds);
    }

    public void evictMembershipCache(UUID conversationId) {
        if (conversationId == null) return;
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(MEMBERS_KEY_PREFIX + conversationId);
            } catch (Exception e) {
                log.debug("Redis evictMembershipCache ignored: {}", e.getMessage());
            }
        }
        localMembershipCache.remove(conversationId);
    }

    public void incrementUnread(Long userId, UUID conversationId) {
        if (userId == null || conversationId == null) return;
        String key = UNREAD_KEY_PREFIX + userId + ":" + conversationId;
        if (redisTemplate != null) {
            try {
                redisTemplate.opsForValue().increment(key);
                redisTemplate.expire(key, UNREAD_TTL);
                return;
            } catch (Exception e) {
                log.debug("Redis incrementUnread fallback: {}", e.getMessage());
            }
        }
        localUnread.merge(key, 1L, Long::sum);
    }

    public void resetUnread(Long userId, UUID conversationId) {
        if (userId == null || conversationId == null) return;
        String key = UNREAD_KEY_PREFIX + userId + ":" + conversationId;
        if (redisTemplate != null) {
            try {
                redisTemplate.opsForValue().set(key, "0", UNREAD_TTL);
            } catch (Exception e) {
                log.debug("Redis resetUnread fallback: {}", e.getMessage());
            }
        }
        localUnread.put(key, 0L);
    }

    public boolean allowRate(String scope, Long userId, int maxRequests, Duration window) {
        if (userId == null) return true;
        String key = RATE_LIMIT_PREFIX + scope + ":" + userId;
        if (redisTemplate != null) {
            try {
                Long count = redisTemplate.opsForValue().increment(key);
                if (count != null && count == 1L) {
                    redisTemplate.expire(key, window);
                }
                return count == null || count <= maxRequests;
            } catch (Exception e) {
                log.debug("Redis rate limit fallback: {}", e.getMessage());
            }
        }
        Instant now = Instant.now();
        RateWindow updated = localRateWindows.compute(key, (k, existing) -> {
            if (existing == null || !existing.expiresAt().isAfter(now)) {
                return new RateWindow(1L, now.plus(window));
            }
            return new RateWindow(existing.count() + 1L, existing.expiresAt());
        });
        return updated.count() <= maxRequests;
    }

    public Map<Long, ChatPresenceResponse> getPresenceMap(Collection<Long> userIds) {
        if (presenceService == null) return Collections.emptyMap();
        return presenceService.getPresenceMap(userIds);
    }

    public ChatPresenceResponse recordPresenceHeartbeat(Long userId) {
        if (presenceService == null) return new ChatPresenceResponse(userId, true, Instant.now());
        return presenceService.recordHeartbeat(userId);
    }
}
