package com.manacommunity.api.cache.listener;

import com.manacommunity.api.cache.CacheKeyConstants;
import com.manacommunity.api.cache.event.BookingCreatedEvent;
import com.manacommunity.api.cache.event.PermissionChangedEvent;
import com.manacommunity.api.cache.event.ResidentUpdatedEvent;
import com.manacommunity.api.cache.event.ShiftChangedEvent;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class CacheInvalidationListener {

    private final StringRedisTemplate redis;
    private final AppUserRepository userRepository;

    @Async
    @EventListener
    public void onPermissionChanged(PermissionChangedEvent event) {
        if (event.getUserId() != null) {
            redis.delete(CacheKeyConstants.userPermissions(event.getUserId()));
        }
        if (event.getRoleId() != null) {
            userRepository.findByRoleEntityId(event.getRoleId())
                    .forEach(u -> redis.delete(CacheKeyConstants.userPermissions(u.getId())));
        }
        log.debug("Invalidated permission cache for user={} role={}", event.getUserId(), event.getRoleId());
    }

    @Async
    @EventListener
    public void onResidentUpdated(ResidentUpdatedEvent event) {
        redis.delete(CacheKeyConstants.communityResidents(event.getCommunityId()));
        redis.delete(CacheKeyConstants.communityPreApproved(event.getCommunityId()));
        log.debug("Invalidated resident cache for community={}", event.getCommunityId());
    }

    @Async
    @EventListener
    public void onBookingCreated(BookingCreatedEvent event) {
        redis.delete(CacheKeyConstants.amenitySlots(event.getAmenityId(), event.getDate()));
        log.debug("Invalidated amenity slots cache amenity={} date={}", event.getAmenityId(), event.getDate());
    }

    @Async
    @EventListener
    public void onShiftChanged(ShiftChangedEvent event) {
        redis.delete(CacheKeyConstants.staffOnDuty(event.getCommunityId()));
        log.debug("Invalidated staff on-duty cache community={}", event.getCommunityId());
    }
}
