package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.mobile.schoolbus.*;
import com.manacommunity.api.mobile.schoolbus.SchoolBusCrewService.LocationUpdate;
import com.manacommunity.api.mobile.schoolbus.SchoolBusCrewService.Mark;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("School bus crew: the driver runs the trip and marks children, and parents are told")
class SchoolBusCrewServiceTest {

    private final SchoolBusRepository buses = mock(SchoolBusRepository.class);
    private final RegisteredChildRepository children = mock(RegisteredChildRepository.class);
    private final BusTripLogRepository trips = mock(BusTripLogRepository.class);
    private final ExpoPushService push = mock(ExpoPushService.class);
    private final SchoolBusCrewService service = new SchoolBusCrewService(buses, children, trips, push);

    private final AppUser driver = AppUser.builder().id(70L).phone("+91-98480 22338").build();
    private final AppUser parent = AppUser.builder().id(80L).fullName("Asha").phone("9000000001").build();
    private SchoolBus bus;
    private RegisteredChild child;
    private final List<BusTripLog> saved = new ArrayList<>();

    @BeforeEach
    void setUp() {
        bus = SchoolBus.builder().id(5L).busNumber("KA-01").schoolName("DPS").driverPhone("9848022338")
                .attendantPhone("9111111111").status("IDLE").build();
        child = RegisteredChild.builder().id(9L).name("Ravi").bus(bus).user(parent).stopName("Gate 2").active(true).build();
        when(buses.findById(5L)).thenReturn(Optional.of(bus));
        when(buses.save(any())).thenAnswer(i -> i.getArgument(0));
        when(children.findByBusIdAndActiveTrue(5L)).thenReturn(List.of(child));
        when(children.findById(9L)).thenReturn(Optional.of(child));
        when(children.save(any())).thenAnswer(i -> i.getArgument(0));
        when(trips.save(any())).thenAnswer(i -> { saved.add(i.getArgument(0)); return i.getArgument(0); });
        when(trips.findByBusIdAndTripDateAndDirection(anyLong(), any(), anyString())).thenAnswer(i -> List.copyOf(saved));
        when(trips.findFirstByBusIdAndChildIdAndTripDateAndDirectionOrderByCreatedAtDesc(anyLong(), anyLong(), any(), anyString()))
                .thenAnswer(i -> saved.stream().filter(t -> t.getChild().getId().equals(i.getArgument(1))).reduce((a, b) -> b));
    }

    @Test
    @DisplayName("Only the bus's driver or attendant (by phone) can run it")
    void crewOnly() {
        assertThat(SchoolBusCrewService.isCrew(bus, driver)).isTrue();
        assertThat(SchoolBusCrewService.isCrew(bus, AppUser.builder().id(1L).phone("09111111111").build())).isTrue();
        AppUser stranger = AppUser.builder().id(2L).phone("9999999999").build();
        assertThatThrownBy(() -> service.startTrip(stranger, 5L, "TO_SCHOOL")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.updateLocation(stranger, 5L, new LocationUpdate(BigDecimal.ONE, BigDecimal.ONE, null, null, null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(buses, never()).save(any());
    }

    @Test
    @DisplayName("A trip to school: every child gets a log, boarding and drop are recorded, and the parent is told each time")
    void tripToSchool() {
        var started = service.startTrip(driver, 5L, "to_school");
        assertThat(bus.getStatus()).isEqualTo("EN_ROUTE_SCHOOL");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getDirection()).isEqualTo("TO_SCHOOL");
        assertThat(started.children().get(0).status()).isEqualTo("EXPECTED");

        service.mark(driver, 5L, 9L, Mark.BOARDED);
        assertThat(saved.get(0).isChildPickedUp()).isTrue();
        assertThat(child.getBoardingStatus()).isEqualTo("ON_BOARD");

        service.mark(driver, 5L, 9L, Mark.DROPPED);
        assertThat(saved.get(0).getDroppedOffAt()).isNotNull();
        verify(push, times(2)).sendToUser(eq(80L), anyString(), anyString(), anyMap(), eq("default"));

        service.endTrip(driver, 5L);
        assertThat(bus.getStatus()).isEqualTo("AT_GATE");
        assertThat(saved.get(0).getArrivalTime()).isNotNull();
    }

    @Test
    @DisplayName("Marks follow the trip: no drop before boarding, no absent while on board, nothing before the trip starts")
    void markRules() {
        assertThatThrownBy(() -> service.mark(driver, 5L, 9L, Mark.BOARDED)).isInstanceOf(IllegalStateException.class);
        service.startTrip(driver, 5L, "FROM_SCHOOL");
        assertThatThrownBy(() -> service.mark(driver, 5L, 9L, Mark.DROPPED)).isInstanceOf(IllegalStateException.class);
        service.mark(driver, 5L, 9L, Mark.BOARDED);
        assertThatThrownBy(() -> service.mark(driver, 5L, 9L, Mark.ABSENT)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.startTrip(driver, 5L, "TO_SCHOOL")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("An absent child is recorded and the parent is told")
    void absent() {
        service.startTrip(driver, 5L, "TO_SCHOOL");
        service.mark(driver, 5L, 9L, Mark.ABSENT);
        assertThat(child.getBoardingStatus()).isEqualTo("ABSENT");
        assertThat(saved.get(0).getNotes()).isEqualTo("ABSENT");
        verify(push).sendToUser(eq(80L), contains("did not board"), anyString(), anyMap(), eq("default"));
    }

    @Test
    @DisplayName("A child on another bus cannot be marked, and bad coordinates are refused")
    void guards() {
        service.startTrip(driver, 5L, "TO_SCHOOL");
        RegisteredChild other = RegisteredChild.builder().id(10L).name("X").active(true)
                .bus(SchoolBus.builder().id(6L).build()).build();
        when(children.findById(10L)).thenReturn(Optional.of(other));
        assertThatThrownBy(() -> service.mark(driver, 5L, 10L, Mark.BOARDED)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.updateLocation(driver, 5L, new LocationUpdate(BigDecimal.valueOf(95), BigDecimal.ONE, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        service.updateLocation(driver, 5L, new LocationUpdate(BigDecimal.valueOf(12.97), BigDecimal.valueOf(77.59), 30, "Gate 2", "DPS", 12));
        assertThat(bus.getCurrentLat()).isEqualByComparingTo("12.97");
        assertThat(bus.getEtaMinutes()).isEqualTo(12);
    }
}
