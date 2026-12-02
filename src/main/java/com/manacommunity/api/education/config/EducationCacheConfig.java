package com.manacommunity.api.education.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Configuration;

/**
 * Cache names and fail-open Redis cache error handling for read-heavy Education timetables
 * and academic calendars using Mana's primary Redis CacheManager.
 */
@Slf4j
@Configuration
public class EducationCacheConfig implements CachingConfigurer {

    public static final String CACHE_TIMETABLE = "education:timetable";
    public static final String CACHE_CALENDAR = "education:calendar";

    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
                log.warn("Education cache GET failed for {}[{}]: {}", cache.getName(), key, e.getMessage());
            }

            @Override
            public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
                log.warn("Education cache PUT failed for {}[{}]: {}", cache.getName(), key, e.getMessage());
            }

            @Override
            public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
                log.warn("Education cache EVICT failed for {}[{}]: {}", cache.getName(), key, e.getMessage());
            }

            @Override
            public void handleCacheClearError(RuntimeException e, Cache cache) {
                log.warn("Education cache CLEAR failed for {}: {}", cache.getName(), e.getMessage());
            }
        };
    }
}
