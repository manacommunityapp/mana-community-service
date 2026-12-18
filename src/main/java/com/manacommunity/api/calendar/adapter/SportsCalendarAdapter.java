package com.manacommunity.api.calendar.adapter;

import com.manacommunity.api.calendar.CalendarType;
import com.manacommunity.api.calendar.EventSource;
import com.manacommunity.api.calendar.dto.CalendarEventDto;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class SportsCalendarAdapter implements CalendarAdapter {

    private final SportsEventRegistrationRepository registrationRepository;
    private final SportsTournamentRepository tournamentRepository;

    @Override public EventSource getSource() { return EventSource.SPORTS_EVENT; }
    @Override public CalendarType getCalendarType() { return CalendarType.SPORTS_CALENDAR; }

    @Override
    public List<CalendarEventDto> fetchEvents(Long communityId, Long userId, Instant from, Instant to) {
        if (communityId == null || userId == null) return List.of();
        return registrationRepository.findByUserId(userId)
                .stream()
                .filter(r -> r.getEvent() != null)
                .filter(r -> r.getStatus() != com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.WITHDRAWN
                        && r.getStatus() != com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.REJECTED)
                .map(r -> {
                    var tournament = tournamentRepository.findByEventId(r.getEvent().getId()).orElse(null);
                    if (tournament == null || tournament.getCommunity() == null
                            || !Objects.equals(tournament.getCommunity().getId(), communityId)
                            || r.getEvent().getStatus() == com.manacommunity.api.sports.model.SportsEventStatus.DRAFT) return null;
                    LocalDate eventStart = r.getEvent().getEventDateStart() != null
                            ? r.getEvent().getEventDateStart() : tournament.getEventDateStart();
                    if (eventStart == null) return null;
                    LocalDate eventEnd = r.getEvent().getEventDateEnd() != null
                            ? r.getEvent().getEventDateEnd()
                            : tournament.getEventDateEnd() != null ? tournament.getEventDateEnd() : eventStart;
                    String rawStartTime = r.getEvent().getStartTime() != null ? r.getEvent().getStartTime() : tournament.getStartTime();
                    String rawEndTime = r.getEvent().getDueTime() != null ? r.getEvent().getDueTime() : tournament.getDueTime();
                    boolean allDay = (rawStartTime == null || rawStartTime.isBlank())
                            && (rawEndTime == null || rawEndTime.isBlank());
                    LocalDateTime startDateTime = eventStart.atTime(allDay ? LocalTime.MIDNIGHT : parseTime(rawStartTime, null));
                    LocalDateTime endDateTime = allDay
                            ? eventEnd.plusDays(1).atStartOfDay()
                            : eventEnd.atTime(parseTime(rawEndTime, null));
                    if (!allDay && (rawEndTime == null || rawEndTime.isBlank())) endDateTime = startDateTime.plusHours(1);
                    if (endDateTime.isBefore(startDateTime)) endDateTime = startDateTime.plusHours(1);
                    Instant start = startDateTime.toInstant(ZoneOffset.UTC);
                    Instant end = endDateTime.toInstant(ZoneOffset.UTC);
                    if (end.isBefore(from) || !start.isBefore(to)) return null;
                    return new CalendarEventDto(
                            "SPORTS_EVENT:" + r.getId(),
                            "Tournament: " + tournament.getName(),
                            tournament.getDescription(), null, start, end, allDay, "UTC",
                            CalendarType.SPORTS_CALENDAR, EventSource.SPORTS_EVENT,
                            String.valueOf(r.getEvent().getId()), "#D97706",
                            r.getEvent().getStatus() == com.manacommunity.api.sports.model.SportsEventStatus.CANCELLED, false,
                            "SPORTS_TOURNAMENT", String.valueOf(tournament.getId()), null
                    );
                })
                .filter(Objects::nonNull)
                .toList();
    }

    private LocalTime parseTime(String eventTime, String tournamentTime) {
        String value = eventTime != null && !eventTime.isBlank() ? eventTime : tournamentTime;
        if (value == null || value.isBlank()) return LocalTime.MIDNIGHT;
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalTime.parse(value, DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
            } catch (DateTimeParseException alsoIgnored) {
                return LocalTime.MIDNIGHT;
            }
        }
    }
}
