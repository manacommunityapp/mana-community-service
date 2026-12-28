package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manacommunity.api.events.entity.EventPoojaBookingParticipant;
import com.manacommunity.api.events.entity.EventPoojaUserRegistration;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.events.repository.EventPoojaBookingParticipantRepository;
import com.manacommunity.api.events.repository.EventPoojaScheduleRepository;
import com.manacommunity.api.events.repository.EventPoojaSlotReservationRepository;
import com.manacommunity.api.events.repository.EventPoojaUserRegistrationRepository;
import com.manacommunity.api.events.service.PoojaSlotReservationService;
import com.manacommunity.api.events.service.impl.EventPoojaUserRegistrationServiceImpl;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import org.hibernate.collection.spi.PersistentBag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("My pooja registrations")
class MyPoojaRegistrationsTest {

    private final EventPoojaUserRegistrationRepository repository = mock(EventPoojaUserRegistrationRepository.class);
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
    private final EventPoojaUserRegistrationServiceImpl service = new EventPoojaUserRegistrationServiceImpl(
            repository,
            mock(CommunityRepository.class),
            mock(PoojaSlotReservationService.class),
            mock(EventPoojaScheduleRepository.class),
            mock(EventBookingRegistrationRepository.class),
            mock(EventPoojaSlotReservationRepository.class),
            mock(EventPoojaBookingParticipantRepository.class),
            json);

    /** As the repository returns it: the participants are not loaded and there is no session left to load them. */
    private static EventPoojaUserRegistration storedBooking(AppUser user) {
        EventPoojaUserRegistration booking = EventPoojaUserRegistration.builder()
                .id(31L)
                .regCode("PJ-2026-0031")
                .eventId(5L)
                .user(user)
                .participantName("Asha")
                .poojaSlotName("Maha Aarti")
                .poojaSlotDate("2026-09-14")
                .poojaSevaTimeSlotsId(8L)
                .status("CONFIRMED")
                .createdAt(LocalDateTime.of(2026, 9, 1, 10, 0))
                .build();
        booking.setParticipants(new PersistentBag<EventPoojaBookingParticipant>());
        return booking;
    }

    @Test
    @DisplayName("are written to JSON although the linked records were never loaded")
    void canBeWrittenToJson() throws Exception {
        AppUser user = AppUser.builder().id(14L).build();
        EventPoojaUserRegistration stored = storedBooking(user);
        assertThatThrownBy(() -> json.writeValueAsString(stored)).hasMessageContaining("lazily initialize");
        when(repository.findByUserIdOrderByCreatedAtDesc(14L)).thenReturn(List.of(stored));

        JsonNode booking = json.readTree(json.writeValueAsString(service.getMyRegistrations(user, 2L))).get(0);

        assertThat(booking.get("id").asLong()).isEqualTo(31L);
        assertThat(booking.get("regCode").asText()).isEqualTo("PJ-2026-0031");
        assertThat(booking.get("participantName").asText()).isEqualTo("Asha");
        assertThat(booking.get("poojaSlotName").asText()).isEqualTo("Maha Aarti");
        assertThat(booking.get("poojaSlotDate").asText()).isEqualTo("2026-09-14");
        assertThat(booking.get("poojaSevaTimeSlotsId").asLong()).isEqualTo(8L);
        assertThat(booking.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(booking.get("createdAt").isNull()).isFalse();
        assertThat(booking.get("user").isNull()).isTrue();
        assertThat(booking.get("participants")).isEmpty();
    }

    @Test
    @DisplayName("leave the stored booking untouched")
    void leavesTheStoredBookingUntouched() {
        AppUser user = AppUser.builder().id(14L).build();
        EventPoojaUserRegistration stored = storedBooking(user);
        when(repository.findByUserIdOrderByCreatedAtDesc(14L)).thenReturn(List.of(stored));

        service.getMyRegistrations(user, 2L);

        assertThat(stored.getUser()).isSameAs(user);
        assertThat(stored.getParticipants()).isInstanceOf(PersistentBag.class);
    }

    @Test
    @DisplayName("are empty without a signed-in user")
    void areEmptyWithoutUser() {
        assertThat(service.getMyRegistrations(null, 2L)).isEmpty();
    }
}
