package com.manacommunity.api.cache;

import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.resilience.RedisResilienceGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.support.SimpleValueWrapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

@Configuration
// Outside the transaction, so a cache hit does not open one. See TransactionOrderingConfig.
@EnableCaching(order = org.springframework.core.Ordered.LOWEST_PRECEDENCE - 2)
public class CacheConfig {

    private static final Duration L1_FRESH_TTL = Duration.ofSeconds(15);
    private static final Duration L1_STALE_TTL = Duration.ofSeconds(120);

    public CacheManager cacheManager(RedisConnectionFactory connectionFactory) {
        return buildResilientCacheManager(connectionFactory, new RedisResilienceGuard());
    }

    @Bean
    public CacheManager cacheManager(
            RedisConnectionFactory connectionFactory,
            ObjectProvider<RedisResilienceGuard> guardProvider) {
        RedisResilienceGuard guard = guardProvider.getIfAvailable(RedisResilienceGuard::new);
        return buildResilientCacheManager(connectionFactory, guard);
    }

    private CacheManager buildResilientCacheManager(
            RedisConnectionFactory connectionFactory,
            RedisResilienceGuard resilienceGuard) {
        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
                .serializeKeysWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new GenericJackson2JsonRedisSerializer()))
                .disableCachingNullValues();

        Map<String, RedisCacheConfiguration> ttls = Map.of(
                CacheKeyConstants.COMMUNITY_CONFIG,      defaults.entryTtl(Duration.ofHours(1)),
                CacheKeyConstants.USER_PERMISSIONS,      defaults.entryTtl(Duration.ofMinutes(15)),
                CacheKeyConstants.COMMUNITY_RESIDENTS,   defaults.entryTtl(Duration.ofMinutes(30)),
                CacheKeyConstants.COMMUNITY_PREAPPROVED, defaults.entryTtl(Duration.ofMinutes(5)),
                CacheKeyConstants.STAFF_ON_DUTY,         defaults.entryTtl(Duration.ofMinutes(10)),
                CacheKeyConstants.AMENITY_SLOTS,         defaults.entryTtl(Duration.ofMinutes(2)),
                CacheKeyConstants.VENDOR_CATALOG,        defaults.entryTtl(Duration.ofMinutes(15)),
                CacheKeyConstants.SKU_STOCK,             defaults.entryTtl(Duration.ofSeconds(30)),
                CacheKeyConstants.DASHBOARD,             defaults.entryTtl(Duration.ofMinutes(5))
        );

        RedisCacheManager redisDelegate = RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaults.entryTtl(Duration.ofMinutes(10)))
                .withInitialCacheConfigurations(ttls)
                .build();

        return new ResilientRedisCacheManager(redisDelegate, resilienceGuard);
    }

    /**
     * Wraps {@link RedisCacheManager} with 3-state circuit-breaking, in-app L1 fallback cache,
     * and DB fallback rate-limiting against Cache Stampedes.
     */
    static final class ResilientRedisCacheManager implements CacheManager {

        private final CacheManager delegate;
        private final RedisResilienceGuard resilienceGuard;
        private final ConcurrentHashMap<String, Cache> wrappers = new ConcurrentHashMap<>();

        ResilientRedisCacheManager(CacheManager delegate, RedisResilienceGuard resilienceGuard) {
            this.delegate = delegate;
            this.resilienceGuard = resilienceGuard;
        }

        @Override
        public Cache getCache(String name) {
            Cache raw = delegate.getCache(name);
            if (raw == null) {
                return null;
            }
            return wrappers.computeIfAbsent(name, k -> new ResilientCache(raw, resilienceGuard));
        }

        @Override
        public Collection<String> getCacheNames() {
            return delegate.getCacheNames();
        }
    }

    static final class ResilientCache implements Cache {

        private final Cache delegate;
        private final RedisResilienceGuard resilienceGuard;

        ResilientCache(Cache delegate, RedisResilienceGuard resilienceGuard) {
            this.delegate = delegate;
            this.resilienceGuard = resilienceGuard;
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public Object getNativeCache() {
            return delegate.getNativeCache();
        }

        @Override
        public ValueWrapper get(Object key) {
            String l1Key = buildLocalKey(key);
            if (!resilienceGuard.isCircuitOpen()) {
                RedisResilienceGuard.RedisCallResult<ValueWrapper> res =
                        resilienceGuard.executeRedisWithStatus(() -> delegate.get(key));
                if (res.available()) {
                    ValueWrapper wrapper = res.value();
                    if (wrapper != null && wrapper.get() != null) {
                        resilienceGuard.putLocal(l1Key, wrapper.get(), L1_FRESH_TTL, L1_STALE_TTL);
                    }
                    return wrapper;
                }
            }

            Optional<Object> local = resilienceGuard.getLocalStaleTolerant(l1Key, Object.class);
            if (local.isPresent()) {
                return new SimpleValueWrapper(local.get());
            }
            // No local cache entry while Redis is OPEN/down: gate DB fallback to protect HikariCP
            resilienceGuard.requireDbFallbackPermitOrThrow();
            return null;
        }

        @Override
        public <T> T get(Object key, Class<T> type) {
            ValueWrapper wrapper = get(key);
            if (wrapper == null) {
                return null;
            }
            Object value = wrapper.get();
            if (type != null && value != null && !type.isInstance(value)) {
                throw new IllegalStateException("Cached value is not of required type [" + type.getName() + "]");
            }
            return (T) value;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(Object key, Callable<T> valueLoader) {
            String l1Key = buildLocalKey(key);
            boolean redisAvailable = false;
            if (!resilienceGuard.isCircuitOpen()) {
                RedisResilienceGuard.RedisCallResult<ValueWrapper> res =
                        resilienceGuard.executeRedisWithStatus(() -> delegate.get(key));
                redisAvailable = res.available();
                if (redisAvailable && res.value() != null) {
                    Object cached = res.value().get();
                    if (cached != null) {
                        resilienceGuard.putLocal(l1Key, cached, L1_FRESH_TTL, L1_STALE_TTL);
                    }
                    return (T) cached;
                }
            }
            if (!redisAvailable) {
                Optional<Object> local = resilienceGuard.getLocalStaleTolerant(l1Key, Object.class);
                if (local.isPresent()) {
                    return (T) local.get();
                }
            }

            T loaded = resilienceGuard.loadCoalescedFromDb(l1Key, null, () -> {
                try {
                    return valueLoader.call();
                } catch (RuntimeException re) {
                    throw re;
                } catch (Exception e) {
                    throw new ValueRetrievalException(key, valueLoader, e);
                }
            });
            if (loaded != null) {
                resilienceGuard.putLocal(l1Key, loaded, L1_FRESH_TTL, L1_STALE_TTL);
                if (redisAvailable && !resilienceGuard.isCircuitOpen()) {
                    resilienceGuard.executeRedisVoid(() -> delegate.put(key, loaded));
                }
            }
            return loaded;
        }

        @Override
        public void put(Object key, Object value) {
            if (value != null) {
                resilienceGuard.putLocal(buildLocalKey(key), value, L1_FRESH_TTL, L1_STALE_TTL);
            } else {
                resilienceGuard.evictLocal(buildLocalKey(key));
            }
            if (!resilienceGuard.isCircuitOpen()) {
                resilienceGuard.executeRedisVoid(() -> delegate.put(key, value));
            }
        }

        @Override
        public ValueWrapper putIfAbsent(Object key, Object value) {
            ValueWrapper existing = get(key);
            if (existing != null) {
                return existing;
            }
            put(key, value);
            return null;
        }

        @Override
        public void evict(Object key) {
            resilienceGuard.evictLocal(buildLocalKey(key));
            if (!resilienceGuard.isCircuitOpen()) {
                resilienceGuard.executeRedisVoid(() -> delegate.evict(key));
            }
        }

        @Override
        public void clear() {
            resilienceGuard.clearLocal();
            if (!resilienceGuard.isCircuitOpen()) {
                resilienceGuard.executeRedisVoid(delegate::clear);
            }
        }

        private String buildLocalKey(Object key) {
            Long communityId = TenantContext.getCommunityId();
            String tenantScope = communityId != null ? ("comm:" + communityId + ":") : "global:";
            return "spring-cache:" + tenantScope + delegate.getName() + ":" + String.valueOf(key);
        }
    }
}
