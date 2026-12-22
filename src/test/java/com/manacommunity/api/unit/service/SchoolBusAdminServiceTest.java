package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.mobile.schoolbus.*;
import com.manacommunity.api.mobile.schoolbus.SchoolBusAdminService.BusRequest;
import com.manacommunity.api.model.Community;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("School buses: the office adds and edits buses and their crew's phone numbers")
class SchoolBusAdminServiceTest {

    private final SchoolBusRepository buses = mock(SchoolBusRepository.class);
    private final RegisteredChildRepository children = mock(RegisteredChildRepository.class);
    private final SchoolBusAdminService service = new SchoolBusAdminService(buses, children);
    private final Community society = Community.builder().id(1L).build();

    @BeforeEach
    void setUp() {
        when(buses.save(any())).thenAnswer(i -> {
            SchoolBus b = i.getArgument(0);
            if (b.getId() == null) b.setId(5L);
            return b;
        });
        when(children.findByBusIdAndActiveTrue(anyLong())).thenReturn(List.of());
    }

    private BusRequest req(String number, String driverPhone, String attendantPhone) {
        return new BusRequest(number, " DPS ", null, "R1", 40, "Ramesh", driverPhone, "Sita", attendantPhone, "07:15 AM", "03:45 PM");
    }

    @Test
    @DisplayName("A bus is added with trimmed details and the crew's phones")
    void create() {
        var view = service.create(society, req(" KA-01-1234 ", "+91 98480 22338", "9111111111"));
        assertThat(view.busNumber()).isEqualTo("KA-01-1234");
        assertThat(view.schoolName()).isEqualTo("DPS");
        assertThat(view.routeName()).isEqualTo("Main Route");
        assertThat(view.driverPhone()).isEqualTo("+91 98480 22338");
        verify(buses).save(argThat(b -> b.getCommunity() == society && "IDLE".equals(b.getStatus())));
    }

    @Test
    @DisplayName("Missing or bad details are refused: bus number, driver phone, same phone twice, capacity, duplicate number")
    void validation() {
        assertThatThrownBy(() -> service.create(society, req(" ", "9848022338", null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create(society, req("B1", "12345", null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create(society, req("B1", "9848022338", "+91 9848022338"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create(society, new BusRequest("B1", "DPS", null, null, 500, "R", "9848022338", null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        when(buses.existsByCommunityIdAndBusNumberIgnoreCase(1L, "b1")).thenReturn(true);
        assertThatThrownBy(() -> service.create(society, req("b1", "9848022338", null))).isInstanceOf(IllegalStateException.class);
        verify(buses, never()).save(any());
    }

    @Test
    @DisplayName("Only the society's own bus can be edited, and a bus with children cannot be removed")
    void editAndDelete() {
        SchoolBus bus = SchoolBus.builder().id(5L).community(society).busNumber("B1").schoolName("DPS")
                .driverName("R").driverPhone("9848022338").status("IDLE").build();
        SchoolBus otherSocietys = SchoolBus.builder().id(6L).community(Community.builder().id(2L).build()).busNumber("X").build();
        when(buses.findById(5L)).thenReturn(Optional.of(bus));
        when(buses.findById(6L)).thenReturn(Optional.of(otherSocietys));

        service.update(1L, 5L, req("B1", "9000000001", null));
        assertThat(bus.getDriverPhone()).isEqualTo("9000000001");
        assertThatThrownBy(() -> service.update(1L, 6L, req("X", "9000000001", null))).isInstanceOf(ResourceNotFoundException.class);

        when(children.findByBusIdAndActiveTrue(5L)).thenReturn(List.of(new RegisteredChild()));
        assertThatThrownBy(() -> service.delete(1L, 5L)).isInstanceOf(IllegalStateException.class);
        verify(buses, never()).delete(any());

        when(children.findByBusIdAndActiveTrue(5L)).thenReturn(List.of());
        service.delete(1L, 5L);
        verify(buses).delete(bus);
    }
}
