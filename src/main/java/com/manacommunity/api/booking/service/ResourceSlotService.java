package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceSlot;
import com.manacommunity.api.booking.repository.ResourceRepository;
import com.manacommunity.api.booking.repository.ResourceSlotRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Slots an amenity's manager sets by hand, such as 6-7 am, 7-8 am and 6-9 pm, instead of equal slots from
 * opening to closing. When an amenity has any, only those can be booked.
 */
@Service
@RequiredArgsConstructor
public class ResourceSlotService {

    static final int MOST_SLOTS = 60;

    private final ResourceSlotRepository slots;
    private final ResourceRepository resources;

    public record Input(String dayOfWeek, String startTime, String endTime, String label) {
    }

    @Transactional(readOnly = true)
    public List<ResourceSlot> all(Long resourceId) {
        return slots.findByResourceIdOrderByDayOfWeekAscStartTimeAsc(resourceId);
    }

    /** The slots offered on one date: those for that weekday and those for every day, earliest first. */
    @Transactional(readOnly = true)
    public List<ResourceSlot> forDate(Long resourceId, LocalDate date) {
        return onDay(all(resourceId), date.getDayOfWeek());
    }

    static List<ResourceSlot> onDay(List<ResourceSlot> all, DayOfWeek day) {
        return all.stream().filter(s -> s.getDayOfWeek() == null || s.getDayOfWeek() == day)
                .sorted(Comparator.comparing(ResourceSlot::getStartTime)).toList();
    }

    /** When an amenity has hand-set slots for the day, a booking must be exactly one of them. */
    @Transactional(readOnly = true)
    public void requireDefinedSlot(Resource resource, LocalDate date, LocalTime start, LocalTime end) {
        List<ResourceSlot> offered = forDate(resource.getId(), date);
        if (offered.isEmpty()) {
            return;
        }
        boolean matches = offered.stream().anyMatch(s -> s.getStartTime().equals(start) && s.getEndTime().equals(end));
        if (!matches) {
            throw new IllegalArgumentException("Pick one of the slots set for " + resource.getName() + " on that day.");
        }
    }

    /** Replaces the whole list. An empty list goes back to equal slots from opening to closing. */
    @Transactional
    public List<ResourceSlot> replace(AppUser manager, Long resourceId, List<Input> input) {
        Resource resource = resources.findById(resourceId)
                .orElseThrow(() -> new ResourceNotFoundException("Resource", "id", String.valueOf(resourceId)));
        Long communityId = manager.getCommunity() == null ? null : manager.getCommunity().getId();
        if (communityId == null || resource.getCommunity() == null || !communityId.equals(resource.getCommunity().getId())) {
            throw new com.manacommunity.api.exception.UnauthorizedActionException("That amenity is not in your community");
        }
        List<ResourceSlot> built = validate(resource, input == null ? List.of() : input);
        slots.deleteAllForResource(resourceId);
        slots.flush();
        return slots.saveAll(built);
    }

    static List<ResourceSlot> validate(Resource resource, List<Input> input) {
        if (input.size() > MOST_SLOTS) {
            throw new InvalidInputException("Set at most " + MOST_SLOTS + " slots.");
        }
        List<ResourceSlot> built = new ArrayList<>();
        for (Input in : input) {
            LocalTime start = time(in.startTime());
            LocalTime end = time(in.endTime());
            if (!end.isAfter(start)) {
                throw new InvalidInputException("Each slot must end after it starts (" + start + " to " + end + ").");
            }
            DayOfWeek day = null;
            if (in.dayOfWeek() != null && !in.dayOfWeek().isBlank()) {
                try {
                    day = DayOfWeek.valueOf(in.dayOfWeek().trim().toUpperCase());
                } catch (IllegalArgumentException e) {
                    throw new InvalidInputException("Day of the week must be MONDAY to SUNDAY, or blank for every day.");
                }
            }
            String label = in.label() == null || in.label().isBlank() ? null : in.label().trim();
            if (label != null && label.length() > 60) {
                throw new InvalidInputException("A slot name can be at most 60 letters.");
            }
            built.add(ResourceSlot.builder().resource(resource).dayOfWeek(day).startTime(start).endTime(end).label(label).build());
        }
        for (DayOfWeek day : DayOfWeek.values()) {
            List<ResourceSlot> that = onDay(built, day);
            for (int i = 1; i < that.size(); i++) {
                if (that.get(i).getStartTime().isBefore(that.get(i - 1).getEndTime())) {
                    throw new InvalidInputException("Slots overlap on " + day.name().toLowerCase() + ": "
                            + that.get(i - 1).getStartTime() + "-" + that.get(i - 1).getEndTime() + " and "
                            + that.get(i).getStartTime() + "-" + that.get(i).getEndTime() + ".");
                }
            }
        }
        return built;
    }

    private static LocalTime time(String value) {
        try {
            return LocalTime.parse(value == null ? "" : value.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Times look like 06:30.");
        }
    }
}
