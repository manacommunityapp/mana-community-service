package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manacommunity.api.events.dto.PoojaReserveResponse;
import com.manacommunity.api.events.entity.EventPoojaBookingParticipant;
import com.manacommunity.api.events.entity.EventPoojaUserRegistration;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.events.repository.EventPoojaBookingParticipantRepository;
import com.manacommunity.api.events.repository.EventPoojaScheduleRepository;
import com.manacommunity.api.events.repository.EventPoojaSlotReservationRepository;
import com.manacommunity.api.events.repository.EventPoojaUserRegistrationRepository;
import com.manacommunity.api.events.service.PoojaSlotReservationService;
import com.manacommunity.api.events.service.impl.EventPoojaUserRegistrationServiceImpl;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.model.AppUser;
import org.hibernate.LazyInitializationException;
import org.hibernate.collection.spi.PersistentBag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Replies are written after the transaction has ended, so a linked record that was not loaded by
 * then cannot be read any more. No reply about a booking may need one.
 */
@DisplayName("Pooja booking replies")
class PoojaBookingRepliesTest {

    private static final long SOCIETY = 2L;

    private final EventPoojaUserRegistrationRepository repository = mock(EventPoojaUserRegistrationRepository.class);
    private final EventPoojaBookingParticipantRepository participants = mock(EventPoojaBookingParticipantRepository.class);
    private final PoojaSlotReservationService reservations = mock(PoojaSlotReservationService.class);
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
    private final EventPoojaUserRegistrationServiceImpl service = new EventPoojaUserRegistrationServiceImpl(
            repository,
            mock(CommunityRepository.class),
            reservations,
            mock(EventPoojaScheduleRepository.class),
            mock(EventBookingRegistrationRepository.class),
            mock(EventPoojaSlotReservationRepository.class),
            participants,
            json);

    private final AppUser admin = AppUser.builder().id(20L).role("ADMIN").build();
    private final EventPoojaUserRegistration stored = storedBooking();

    /** Like a stored member after the transaction: the id is known, reading anything else fails. */
    private static class NotLoadedUser extends AppUser {
        @Override
        public Long getId() {
            return 14L;
        }

        @Override
        public String getFullName() {
            throw new LazyInitializationException("could not initialize proxy - no Session");
        }
    }

    private static EventPoojaUserRegistration storedBooking() {
        Community society = new Community();
        society.setId(SOCIETY);
        EventPoojaUserRegistration booking = EventPoojaUserRegistration.builder()
                .id(31L)
                .regCode("PJ-2026-0031")
                .eventId(5L)
                .user(new NotLoadedUser())
                .community(society)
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

    @BeforeEach
    void signInAsEventAdministrator() {
        UserPrincipal principal = new UserPrincipal(admin.getId(), null, null,
                List.of(new SimpleGrantedAuthority("ROLE_EVENT_ADMIN")), admin, SOCIETY);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        when(repository.findById(31L)).thenReturn(Optional.of(stored));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private JsonNode reply(Object body) throws Exception {
        return json.readTree(json.writeValueAsString(body));
    }

    private static void assertIsTheBooking(JsonNode booking) {
        assertThat(booking.get("id").asLong()).isEqualTo(31L);
        assertThat(booking.get("regCode").asText()).isEqualTo("PJ-2026-0031");
        assertThat(booking.get("participantName").asText()).isEqualTo("Asha");
        assertThat(booking.get("poojaSlotName").asText()).isEqualTo("Maha Aarti");
        assertThat(booking.get("poojaSlotDate").asText()).isEqualTo("2026-09-14");
        assertThat(booking.get("poojaSevaTimeSlotsId").asLong()).isEqualTo(8L);
        assertThat(booking.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(booking.get("createdAt").isNull()).isFalse();
        assertThat(booking.has("user")).isFalse();
        assertThat(booking.has("community")).isFalse();
        assertThat(booking.has("participants")).isFalse();
    }

    @Test
    @DisplayName("a member's own bookings")
    void ownBookings() throws Exception {
        when(repository.findByUserIdOrderByCreatedAtDesc(14L)).thenReturn(List.of(stored));

        assertIsTheBooking(reply(service.getMyRegistrations(AppUser.builder().id(14L).build(), SOCIETY)).get(0));
    }

    @Test
    @DisplayName("no bookings without a signed-in user")
    void noBookingsWithoutUser() {
        assertThat(service.getMyRegistrations(null, SOCIETY)).isEmpty();
    }

    @Test
    @DisplayName("every booking of the society, for staff")
    void societyBookings() throws Exception {
        when(repository.findByCommunityIdOrderByCreatedAtDesc(SOCIETY)).thenReturn(List.of(stored));

        assertIsTheBooking(reply(service.getRegistrationsByCommunity(SOCIETY, null)).get(0));
    }

    @Test
    @DisplayName("one booking")
    void oneBooking() throws Exception {
        assertIsTheBooking(reply(service.getRegistrationById(31L, admin)));
    }

    @Test
    @DisplayName("an edited booking")
    void editedBooking() throws Exception {
        EventPoojaUserRegistration patch = new EventPoojaUserRegistration();
        patch.setNotes("Front row");

        JsonNode booking = reply(service.updateRegistration(31L, patch, admin));

        assertIsTheBooking(booking);
        assertThat(booking.get("notes").asText()).isEqualTo("Front row");
    }

    @Test
    @DisplayName("a rescheduled booking")
    void rescheduledBooking() throws Exception {
        PoojaReserveResponse held = mock(PoojaReserveResponse.class);
        when(held.getReservationId()).thenReturn(77L);
        when(reservations.reserve(any(), any(), any())).thenReturn(held);

        JsonNode booking = reply(service.reschedule(31L, 9L, "key", admin));

        assertIsTheBooking(booking);
        assertThat(booking.get("scheduleId").asLong()).isEqualTo(9L);
    }

    @Test
    @DisplayName("a booking the office makes for a member")
    void bookingForAMember() throws Exception {
        EventPoojaUserRegistration request = new EventPoojaUserRegistration();
        request.setRegCode("PJ-2026-0032");
        request.setParticipantName("Ravi");

        JsonNode booking = reply(service.createRegistration(request, new NotLoadedUser(), SOCIETY, true));

        assertThat(booking.get("regCode").asText()).isEqualTo("PJ-2026-0032");
        assertThat(booking.has("user")).isFalse();
    }

    @Test
    @DisplayName("a new booking gets its own number, whatever the request says")
    void newBookingGetsItsOwnNumber() {
        EventPoojaUserRegistration request = new EventPoojaUserRegistration();
        request.setId(31L);
        request.setRegCode("PJ-2026-0033");
        request.setParticipantName("Ravi");

        service.createRegistration(request, AppUser.builder().id(15L).build(), SOCIETY, true);

        ArgumentCaptor<EventPoojaUserRegistration> saved = ArgumentCaptor.forClass(EventPoojaUserRegistration.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getId()).isNull();
    }

    @Test
    @DisplayName("the people coming to a booking")
    void people() throws Exception {
        EventPoojaBookingParticipant person = EventPoojaBookingParticipant.builder()
                .id(4L).registration(stored).name("Asha").build();
        when(participants.findByRegistrationIdOrderByIdAsc(31L)).thenReturn(List.of(person));

        JsonNode reply = reply(service.getParticipantsByRegistrationId(31L, admin)).get(0);

        assertThat(reply.get("name").asText()).isEqualTo("Asha");
        assertThat(reply.has("registration")).isFalse();
    }

    @Test
    @DisplayName("a request may still name the member")
    void requestMayNameTheMember() throws Exception {
        EventPoojaUserRegistration request = json.readValue(
                "{\"participantName\":\"Asha\",\"user\":{\"id\":14}}", EventPoojaUserRegistration.class);

        assertThat(request.getUser().getId()).isEqualTo(14L);
    }
}
