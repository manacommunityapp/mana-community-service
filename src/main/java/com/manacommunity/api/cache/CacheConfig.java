package com.manacommunity.api.cache;

import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.Map;

@Configuration
@EnableCaching
public class CacheConfig {

    @Bean
    public CacheManager cacheManager(RedisConnectionFactory connectionFactory) {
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

        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaults.entryTtl(Duration.ofMinutes(10)))
                .withInitialCacheConfigurations(ttls)
                .build();
    }
}
