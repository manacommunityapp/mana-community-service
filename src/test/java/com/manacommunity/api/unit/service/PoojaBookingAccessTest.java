package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.events.controller.EventPoojaUserRegistrationController;
import com.manacommunity.api.events.dto.PoojaRegistrationSummaryResponse;
import com.manacommunity.api.events.entity.EventPoojaUserRegistration;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.events.repository.EventPoojaBookingParticipantRepository;
import com.manacommunity.api.events.repository.EventPoojaScheduleRepository;
import com.manacommunity.api.events.repository.EventPoojaSlotReservationRepository;
import com.manacommunity.api.events.repository.EventPoojaUserRegistrationRepository;
import com.manacommunity.api.events.service.EventPoojaUserRegistrationService;
import com.manacommunity.api.events.service.PoojaSlotReservationService;
import com.manacommunity.api.events.service.impl.EventPoojaUserRegistrationServiceImpl;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Who may see and change a pooja booking")
class PoojaBookingAccessTest {

    private static final long SOCIETY = 2L;
    private static final long OTHER_SOCIETY = 3L;
    private static final AppUser OWNER = AppUser.builder().id(14L).build();
    private static final AppUser NEIGHBOUR = AppUser.builder().id(15L).build();

    private final EventPoojaUserRegistrationRepository repository = mock(EventPoojaUserRegistrationRepository.class);
    private final EventPoojaBookingParticipantRepository participants = mock(EventPoojaBookingParticipantRepository.class);
    private final PoojaSlotReservationService reservations = mock(PoojaSlotReservationService.class);
    private final EventPoojaUserRegistrationServiceImpl service = new EventPoojaUserRegistrationServiceImpl(
            repository, mock(CommunityRepository.class), reservations, mock(EventPoojaScheduleRepository.class),
            mock(EventBookingRegistrationRepository.class), mock(EventPoojaSlotReservationRepository.class),
            participants, new ObjectMapper());

    private final EventPoojaUserRegistration booking = booking(31L, OWNER, 5L);

    private static EventPoojaUserRegistration booking(Long id, AppUser user, Long poojaSevaId) {
        Community society = new Community();
        society.setId(SOCIETY);
        return EventPoojaUserRegistration.builder().id(id).user(user).community(society).poojaSevaId(poojaSevaId)
                .participantName("Asha").phone("9000000000").status("CONFIRMED").build();
    }

    private static UserPrincipal signIn(AppUser user, long society, String... authorities) {
        UserPrincipal principal = new UserPrincipal(user.getId(), null, null,
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList(), user, society);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return principal;
    }

    @BeforeEach
    void storeBookings() {
        when(repository.findById(31L)).thenReturn(Optional.of(booking));
        when(repository.findByCommunityIdOrderByCreatedAtDesc(SOCIETY))
                .thenReturn(List.of(booking, booking(32L, NEIGHBOUR, 5L), booking(33L, NEIGHBOUR, 6L)));
        when(repository.findByUserIdOrderByCreatedAtDesc(NEIGHBOUR.getId()))
                .thenReturn(List.of(booking(32L, NEIGHBOUR, 5L), booking(33L, NEIGHBOUR, 6L)));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("a neighbour can neither read nor change it")
    void neighbourIsRefused() {
        signIn(NEIGHBOUR, SOCIETY, "ROLE_USER", "Register Event");

        assertRefused();
    }

    @Test
    @DisplayName("another society's administrator can neither read nor change it")
    void otherSocietysAdministratorIsRefused() {
        signIn(NEIGHBOUR, OTHER_SOCIETY, "ROLE_ADMIN");

        assertRefused();
    }

    private void assertRefused() {
        assertThatThrownBy(() -> service.getRegistrationById(31L, NEIGHBOUR)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getParticipantsByRegistrationId(31L, NEIGHBOUR)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.updateRegistration(31L, new EventPoojaUserRegistration(), NEIGHBOUR)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.reschedule(31L, 9L, "key", NEIGHBOUR)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.cancelRegistration(31L, NEIGHBOUR)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.deleteRegistration(31L, NEIGHBOUR)).isInstanceOf(ResourceNotFoundException.class);

        verify(participants, never()).findByRegistrationIdOrderByIdAsc(any());
        verify(repository, never()).save(any());
        verify(repository, never()).delete(any());
        verify(reservations, never()).releaseReservation(any());
    }

    @Test
    @DisplayName("its owner can read and cancel it")
    void ownerIsAllowed() {
        signIn(OWNER, SOCIETY, "ROLE_USER");

        assertThat(service.getRegistrationById(31L, OWNER)).isSameAs(booking);
        service.cancelRegistration(31L, OWNER);
        assertThat(booking.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("the society's event administrator can read and cancel it")
    void eventAdministratorIsAllowed() {
        signIn(NEIGHBOUR, SOCIETY, "ROLE_EVENT_ADMIN");

        assertThat(service.getRegistrationById(31L, NEIGHBOUR)).isSameAs(booking);
        service.cancelRegistration(31L, NEIGHBOUR);
        assertThat(booking.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("the summary lists only a member's own bookings")
    void summaryForAMember() {
        signIn(NEIGHBOUR, SOCIETY, "ROLE_USER");

        assertThat(service.getRegistrationSummaries(NEIGHBOUR, SOCIETY, null))
                .extracting(PoojaRegistrationSummaryResponse::getId).containsExactly(32L, 33L);
        assertThat(service.getRegistrationSummaries(NEIGHBOUR, SOCIETY, 6L))
                .extracting(PoojaRegistrationSummaryResponse::getId).containsExactly(33L);
    }

    @Test
    @DisplayName("the summary lists every booking for the society's staff, and not for another society's")
    void summaryForStaff() {
        signIn(NEIGHBOUR, SOCIETY, "ROLE_EVENT_ADMIN");
        assertThat(service.getRegistrationSummaries(NEIGHBOUR, SOCIETY, null)).hasSize(3);

        signIn(NEIGHBOUR, OTHER_SOCIETY, "ROLE_EVENT_ADMIN");
        assertThat(service.getRegistrationSummaries(NEIGHBOUR, SOCIETY, null))
                .extracting(PoojaRegistrationSummaryResponse::getId).containsExactly(32L, 33L);
    }

    @Test
    @DisplayName("an administrator naming another society in the request sees only their own bookings")
    void listForAnotherSociety() {
        AppUser admin = mock(AppUser.class);
        when(admin.getId()).thenReturn(20L);
        when(admin.hasRole("ADMIN")).thenReturn(true);
        LoggedInUserService users = mock(LoggedInUserService.class);
        when(users.resolve(any())).thenReturn(admin);
        EventPoojaUserRegistrationService bookings = mock(EventPoojaUserRegistrationService.class);
        var controller = new EventPoojaUserRegistrationController(bookings, users, mock(AppUserRepository.class));

        controller.getAllRegistrations(signIn(admin, OTHER_SOCIETY, "ROLE_ADMIN"), SOCIETY, null);
        verify(bookings).getMyRegistrations(admin, SOCIETY);
        verify(bookings, never()).getRegistrationsByCommunity(any(), any());

        controller.getAllRegistrations(signIn(admin, SOCIETY, "ROLE_ADMIN"), SOCIETY, null);
        verify(bookings).getRegistrationsByCommunity(SOCIETY, null);
    }
}
