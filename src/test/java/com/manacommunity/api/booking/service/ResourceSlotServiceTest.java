package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceSlot;
import com.manacommunity.api.booking.repository.ResourceRepository;
import com.manacommunity.api.booking.repository.ResourceSlotRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ResourceSlotServiceTest {

    ResourceSlotRepository slots = mock(ResourceSlotRepository.class);
    ResourceRepository resources = mock(ResourceRepository.class);
    ResourceSlotService service = new ResourceSlotService(slots, resources);
    Resource gym = Resource.builder().id(9L).name("Gym").community(Community.builder().id(5L).build()).build();
    AppUser manager;

    @BeforeEach
    void setUp() {
        manager = mock(AppUser.class);
        when(manager.getCommunity()).thenReturn(Community.builder().id(5L).build());
        when(resources.findById(9L)).thenReturn(Optional.of(gym));
        when(slots.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    }

    ResourceSlotService.Input slot(String day, String from, String to) {
        return new ResourceSlotService.Input(day, from, to, null);
    }

    ResourceSlot built(DayOfWeek day, String from, String to) {
        return ResourceSlot.builder().resource(gym).dayOfWeek(day).startTime(LocalTime.parse(from)).endTime(LocalTime.parse(to)).build();
    }

    @Test
    void unevenSlotsAreKept_andEverydaySlotsMixWithWeekdayOnes() {
        List<ResourceSlot> saved = service.replace(manager, 9L,
                List.of(slot(null, "06:00", "07:00"), slot(null, "07:00", "08:00"), slot("SATURDAY", "08:00", "11:00")));
        assertThat(saved).hasSize(3);
        verify(slots).deleteAllForResource(9L);
        assertThat(ResourceSlotService.onDay(saved, DayOfWeek.MONDAY)).hasSize(2);
        assertThat(ResourceSlotService.onDay(saved, DayOfWeek.SATURDAY)).hasSize(3);
    }

    @Test
    void overlapsBackwardsAndBadTimesAreRefused() {
        assertThatThrownBy(() -> service.replace(manager, 9L, List.of(slot(null, "06:00", "08:00"), slot(null, "07:30", "09:00"))))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("overlap");
        assertThatThrownBy(() -> service.replace(manager, 9L, List.of(slot(null, "08:00", "07:00")))).hasMessageContaining("end after");
        assertThatThrownBy(() -> service.replace(manager, 9L, List.of(slot(null, "6am", "7am")))).hasMessageContaining("06:30");
        assertThatThrownBy(() -> service.replace(manager, 9L, List.of(slot("FUNDAY", "06:00", "07:00")))).hasMessageContaining("MONDAY");
        verify(slots, never()).deleteAllForResource(9L);
    }

    @Test
    void aSlotOnADifferentDayDoesNotClashWithAnEverydaySlotsNeighbour() {
        service.replace(manager, 9L, List.of(slot("MONDAY", "06:00", "08:00"), slot("TUESDAY", "07:00", "09:00")));
    }

    @Test
    void anotherCommunitysAmenityCannotBeChanged() {
        when(manager.getCommunity()).thenReturn(Community.builder().id(99L).build());
        assertThatThrownBy(() -> service.replace(manager, 9L, List.of())).isInstanceOf(UnauthorizedActionException.class);
    }

    @Test
    void whenSlotsAreSetABookingMustBeExactlyOne_andNoSlotsMeansAnyTime() {
        LocalDate monday = LocalDate.of(2026, 12, 7);
        when(slots.findByResourceIdOrderByDayOfWeekAscStartTimeAsc(9L)).thenReturn(List.of(built(null, "06:00", "07:00"), built(null, "07:00", "09:00")));
        service.requireDefinedSlot(gym, monday, LocalTime.of(7, 0), LocalTime.of(9, 0));
        assertThatThrownBy(() -> service.requireDefinedSlot(gym, monday, LocalTime.of(6, 30), LocalTime.of(7, 30)))
                .hasMessageContaining("Pick one of the slots");
        when(slots.findByResourceIdOrderByDayOfWeekAscStartTimeAsc(9L)).thenReturn(List.of());
        service.requireDefinedSlot(gym, monday, LocalTime.of(6, 30), LocalTime.of(7, 30));
    }
}
