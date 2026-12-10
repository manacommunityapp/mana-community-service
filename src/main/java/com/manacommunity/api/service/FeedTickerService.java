package com.manacommunity.api.service;

import com.manacommunity.api.dto.FeedTickerResponse;
import com.manacommunity.api.dto.FeedTickerResponse.EventTickerItem;
import com.manacommunity.api.dto.FeedTickerResponse.TournamentTickerItem;
import com.manacommunity.api.dto.NotificationSummaryResponse;
import com.manacommunity.api.events.dto.EventTickerView;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.repository.NotificationRepository;
import com.manacommunity.api.sports.dto.TournamentTickerView;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Provides a consolidated, community-scoped, projection-backed ticker payload
 * for the community Feed without hydrating registrations, media URLs, or full event trees.
 */
@Service
@RequiredArgsConstructor
public class FeedTickerService {

    private static final long TICKER_CACHE_TTL_MS = 30_000L;
    private static final long ALL_COMMUNITIES_KEY = -1L;

    private record CachedItems<T>(List<T> items, long timestamp) {}

    private final ConcurrentHashMap<Long, CachedItems<EventTickerItem>> eventsCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CachedItems<TournamentTickerItem>> tournamentsCache = new ConcurrentHashMap<>();

    private final EventCommunityRepository eventCommunityRepository;
    private final SportsTournamentRepository sportsTournamentRepository;
    private final NotificationRepository notificationRepository;

    @Transactional(readOnly = true)
    public FeedTickerResponse getTicker(
            AppUser currentUser,
            boolean includeEvents,
            boolean includeSports,
            boolean includeNotices) {
        if (currentUser == null) {
            return new FeedTickerResponse(List.of(), List.of(), List.of());
        }

        boolean isSuperAdmin = currentUser.hasRole("SUPER_ADMIN");
        Long communityId = currentUser.getCommunity() != null ? currentUser.getCommunity().getId() : null;
        if (communityId == null && !isSuperAdmin) {
            return new FeedTickerResponse(List.of(), List.of(), List.of());
        }

        List<EventTickerItem> events = includeEvents ? getCachedEvents(communityId) : List.of();
        List<TournamentTickerItem> tournaments = includeSports ? getCachedTournaments(communityId) : List.of();
        List<NotificationSummaryResponse> notices = List.of();
        if (includeNotices && currentUser.getId() != null) {
            Page<NotificationSummaryResponse> page =
                    notificationRepository.findSummaryByUserId(currentUser.getId(), PageRequest.of(0, 5));
            notices = page != null ? page.getContent() : List.of();
        }

        return new FeedTickerResponse(events, tournaments, notices);
    }

    private List<EventTickerItem> getCachedEvents(Long communityId) {
        long key = communityId != null ? communityId : ALL_COMMUNITIES_KEY;
        long now = System.currentTimeMillis();
        CachedItems<EventTickerItem> cached = eventsCache.get(key);
        if (cached != null && (now - cached.timestamp()) < TICKER_CACHE_TTL_MS) {
            return cached.items();
        }
        List<EventTickerItem> items = eventCommunityRepository.findTickerEvents(communityId).stream()
                .map(FeedTickerService::toEventItem)
                .toList();
        eventsCache.put(key, new CachedItems<>(items, now));
        return items;
    }

    private List<TournamentTickerItem> getCachedTournaments(Long communityId) {
        long key = communityId != null ? communityId : ALL_COMMUNITIES_KEY;
        long now = System.currentTimeMillis();
        CachedItems<TournamentTickerItem> cached = tournamentsCache.get(key);
        if (cached != null && (now - cached.timestamp()) < TICKER_CACHE_TTL_MS) {
            return cached.items();
        }
        List<TournamentTickerItem> items = sportsTournamentRepository.findTickerTournaments(communityId).stream()
                .map(FeedTickerService::toTournamentItem)
                .toList();
        tournamentsCache.put(key, new CachedItems<>(items, now));
        return items;
    }

    private static EventTickerItem toEventItem(EventTickerView v) {
        return new EventTickerItem(
                v.getId(),
                v.getTitle(),
                v.getType() != null ? v.getType().name() : null,
                v.getCategory(),
                v.getStatus() != null ? v.getStatus().name() : null,
                v.getStartDate() != null ? v.getStartDate().toString() : null,
                v.getEndDate() != null ? v.getEndDate().toString() : null,
                v.getStartTime() != null ? v.getStartTime().toString() : null,
                v.getEndTime() != null ? v.getEndTime().toString() : null,
                v.getVenue(),
                v.getLocation(),
                v.getPriceType() != null ? v.getPriceType().name() : null
        );
    }

    private static TournamentTickerItem toTournamentItem(TournamentTickerView v) {
        return new TournamentTickerItem(
                v.getId(),
                v.getName(),
                v.getRegistrationStatus() != null ? v.getRegistrationStatus().name() : null,
                v.getEventDateStart() != null ? v.getEventDateStart().toString() : null,
                v.getEventDateEnd() != null ? v.getEventDateEnd().toString() : null,
                v.getRegistrationDateStart() != null ? v.getRegistrationDateStart().toString() : null,
                v.getRegistrationDateEnd() != null ? v.getRegistrationDateEnd().toString() : null,
                v.getStartTime(),
                v.getDueTime(),
                null,
                v.getUpdatedAt() != null ? v.getUpdatedAt().toString() : null
        );
    }
}
