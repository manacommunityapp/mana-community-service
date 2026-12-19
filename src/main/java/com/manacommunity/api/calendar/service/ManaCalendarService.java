package com.manacommunity.api.calendar.service;

import com.manacommunity.api.calendar.dto.CalendarDtos.*;
import com.manacommunity.api.calendar.model.CalendarDomain;
import com.manacommunity.api.calendar.model.CalendarEventItem;
import com.manacommunity.api.calendar.repository.CalendarEventRepository;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ManaCalendarService {

    private final CalendarEventRepository calendarEventRepository;

    private static final Map<CalendarDomain, String> DOMAIN_COLORS = Map.ofEntries(
            Map.entry(CalendarDomain.EVENT, "#8B5CF6"),
            Map.entry(CalendarDomain.POOJA, "#F97316"),
            Map.entry(CalendarDomain.SPORTS, "#10B981"),
            Map.entry(CalendarDomain.ACADEMY, "#6366F1"),
            Map.entry(CalendarDomain.TRIP, "#06B6D4"),
            Map.entry(CalendarDomain.GOVERNANCE, "#F59E0B"),
            Map.entry(CalendarDomain.GROUP_BUY_PICKUP, "#F43F5E"),
            Map.entry(CalendarDomain.BOOKING, "#3B82F6"),
            Map.entry(CalendarDomain.PAYMENT, "#EF4444"),
            Map.entry(CalendarDomain.MAINTENANCE, "#64748B"),
            Map.entry(CalendarDomain.COMMUNITY_MARKET, "#14B8A6")
    );

    private static final Map<CalendarDomain, String> DOMAIN_ICONS = Map.ofEntries(
            Map.entry(CalendarDomain.EVENT, "sparkles"),
            Map.entry(CalendarDomain.POOJA, "flame"),
            Map.entry(CalendarDomain.SPORTS, "trophy"),
            Map.entry(CalendarDomain.ACADEMY, "school"),
            Map.entry(CalendarDomain.TRIP, "compass"),
            Map.entry(CalendarDomain.GOVERNANCE, "shield"),
            Map.entry(CalendarDomain.GROUP_BUY_PICKUP, "bag"),
            Map.entry(CalendarDomain.BOOKING, "calendar"),
            Map.entry(CalendarDomain.PAYMENT, "card"),
            Map.entry(CalendarDomain.MAINTENANCE, "construct"),
            Map.entry(CalendarDomain.COMMUNITY_MARKET, "cart")
    );

    @Transactional(readOnly = true)
    public List<CalendarEventItemDto> getTimeline(
            AppUser user,
            LocalDateTime from,
            LocalDateTime to,
            CalendarDomain domain,
            boolean onlyMine,
            String query) {

        LocalDateTime start = from != null ? from : LocalDateTime.now().minusDays(3);
        LocalDateTime end = to != null ? to : LocalDateTime.now().plusDays(30);
        if (end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Calendar end must be on or after start");
        }

        Long communityId = user != null && user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId == null) {
            return List.of();
        }

        List<CalendarEventItem> directEvents;
        if (domain != null) {
            directEvents = calendarEventRepository.findOverlappingCommunityEventsByDomain(communityId, domain, start, end);
        } else {
            directEvents = calendarEventRepository.findOverlappingCommunityEvents(communityId, start, end);
        }

        List<CalendarEventItemDto> allItems = new ArrayList<>();

        // 1. Map custom calendar records
        for (CalendarEventItem item : directEvents) {
            boolean isMine = item.getCreatedByUser() != null && user != null && item.getCreatedByUser().getId().equals(user.getId());
            allItems.add(toDto(item, isMine));
        }

        // Filter by domain
        if (domain != null) {
            allItems = allItems.stream().filter(e -> e.getDomain() == domain).collect(Collectors.toList());
        }

        // Filter by onlyMine
        if (onlyMine) {
            allItems = allItems.stream().filter(CalendarEventItemDto::isMyItem).collect(Collectors.toList());
        }

        // Filter by text search
        if (query != null && !query.isBlank()) {
            String q = query.toLowerCase();
            allItems = allItems.stream()
                    .filter(e -> e.getTitle().toLowerCase().contains(q) ||
                                 (e.getLocation() != null && e.getLocation().toLowerCase().contains(q)) ||
                                 (e.getDescription() != null && e.getDescription().toLowerCase().contains(q)))
                    .collect(Collectors.toList());
        }

        // Sort chronologically
        allItems.sort(Comparator.comparing(CalendarEventItemDto::getStartTime));
        return allItems;
    }

    @Transactional
    public CalendarEventItemDto createEvent(AppUser user, CreateCalendarEventRequest req) {
        if (user.getCommunity() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A community is required to create a calendar event");
        }
        if (req.getEndTime().isBefore(req.getStartTime())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Event end must be on or after start");
        }
        CalendarEventItem item = CalendarEventItem.builder()
                .domain(req.getDomain())
                .title(req.getTitle())
                .description(req.getDescription())
                .location(req.getLocation())
                .startTime(req.getStartTime())
                .endTime(req.getEndTime())
                .isAllDay(req.isAllDay())
                .priority(req.getPriority() != null ? req.getPriority() : NotificationPriority.NORMAL)
                .badge(req.getBadge())
                .targetRoute(req.getTargetRoute())
                .actionLabel(req.getActionLabel() != null ? req.getActionLabel() : "View Details")
                .organizerName(req.getOrganizerName() != null ? req.getOrganizerName() : user.getFullName())
                .targetTower(req.getTargetTower())
                .communityId(user.getCommunity() != null ? user.getCommunity().getId() : null)
                .createdByUser(user)
                .build();

        CalendarEventItem saved = calendarEventRepository.save(item);
        return toDto(saved, true);
    }

    @Transactional(readOnly = true)
    public CalendarMonthSummaryDto getMonthSummary(Long communityId, YearMonth ym) {
        YearMonth month = ym != null ? ym : YearMonth.now();
        LocalDateTime from = month.atDay(1).atStartOfDay();
        LocalDateTime to = month.atEndOfMonth().atTime(23, 59, 59);

        List<CalendarEventItem> events = communityId == null
                ? List.of()
                : calendarEventRepository.findOverlappingCommunityEvents(communityId, from, to);
        Map<String, Integer> counts = new HashMap<>();
        Map<String, List<String>> dateDomains = new HashMap<>();

        for (CalendarEventItem e : events) {
            LocalDate firstDay = e.getStartTime().toLocalDate().isBefore(month.atDay(1))
                    ? month.atDay(1) : e.getStartTime().toLocalDate();
            LocalDate lastDay = e.getEndTime().toLocalDate().isAfter(month.atEndOfMonth())
                    ? month.atEndOfMonth() : e.getEndTime().toLocalDate();
            for (LocalDate day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
                String dateStr = day.toString();
                counts.merge(dateStr, 1, Integer::sum);
                List<String> domains = dateDomains.computeIfAbsent(dateStr, k -> new ArrayList<>());
                if (!domains.contains(e.getDomain().name())) domains.add(e.getDomain().name());
            }
        }

        return CalendarMonthSummaryDto.builder()
                .yearMonth(month.toString())
                .dateCounts(counts)
                .dateDomains(dateDomains)
                .totalEvents(events.size())
                .build();
    }

    public String generateGoogleCalendarLink(String title, String desc, String location, LocalDateTime start, LocalDateTime end) {
        try {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
            String dates = start.format(fmt) + "/" + (end != null ? end.format(fmt) : start.plusHours(1).format(fmt));
            return String.format("https://calendar.google.com/calendar/r/eventedit?text=%s&dates=%s&details=%s&location=%s",
                    URLEncoder.encode(title, StandardCharsets.UTF_8),
                    dates,
                    URLEncoder.encode(desc != null ? desc : "", StandardCharsets.UTF_8),
                    URLEncoder.encode(location != null ? location : "", StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            return "#";
        }
    }

    private CalendarEventItemDto toDto(CalendarEventItem item, boolean isMine) {
        return CalendarEventItemDto.builder()
                .id("cal-" + item.getId())
                .domain(item.getDomain())
                .title(item.getTitle())
                .description(item.getDescription())
                .location(item.getLocation())
                .startTime(item.getStartTime())
                .endTime(item.getEndTime())
                .isAllDay(item.isAllDay())
                .priority(item.getPriority())
                .badge(item.getBadge())
                .color(DOMAIN_COLORS.getOrDefault(item.getDomain(), "#6366F1"))
                .icon(DOMAIN_ICONS.getOrDefault(item.getDomain(), "calendar"))
                .organizerName(item.getOrganizerName())
                .targetRoute(item.getTargetRoute() != null ? item.getTargetRoute() : "/calendar")
                .actionLabel(item.getActionLabel() != null ? item.getActionLabel() : "View Details")
                .isMyItem(isMine)
                .googleCalendarUrl(generateGoogleCalendarLink(item.getTitle(), item.getDescription(), item.getLocation(), item.getStartTime(), item.getEndTime()))
                .build();
    }

}
