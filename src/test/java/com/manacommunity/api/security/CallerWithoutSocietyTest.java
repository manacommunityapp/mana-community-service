package com.manacommunity.api.security;

import com.manacommunity.api.booking.repository.BusinessRuleRepository;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.booking.service.BookingRuleService;
import com.manacommunity.api.booking.service.ResourceBookingService;
import com.manacommunity.api.booking.entity.BusinessRule;
import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** An account that belongs to no society must not be able to act on one society's records. */
@ExtendWith(MockitoExtension.class)
class CallerWithoutSocietyTest {

    @Mock private BusinessRuleRepository ruleRepo;
    @Mock private ResourceBookingRepository bookingRepo;
    @InjectMocks private BookingRuleService rules;
    @InjectMocks private ResourceBookingService bookings;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void cannotDeactivateASocietysRule() {
        BusinessRule rule = BusinessRule.builder().community(society()).build();
        when(ruleRepo.findById(5L)).thenReturn(Optional.of(rule));
        signIn("ROLE_ADMIN");

        assertThatThrownBy(() -> rules.deleteRule(5L, null)).isInstanceOf(AccessDeniedException.class);

        verify(ruleRepo, never()).save(any());
    }

    @Test
    void cannotApproveCancelOrReadTheHistoryOfASocietysBooking() {
        ResourceBooking booking = ResourceBooking.builder().community(society()).build();
        when(bookingRepo.findById(9L)).thenReturn(Optional.of(booking));
        signIn("ROLE_ADMIN");
        AppUser homeless = AppUser.builder().id(3L).build();

        assertThatThrownBy(() -> bookings.approveBooking(9L, homeless, "ok"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> bookings.rejectBooking(9L, homeless, "no"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> bookings.adminCancelBooking(9L, homeless, "reason"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> bookings.getAuditHistory(9L, null, PageRequest.of(0, 10)))
                .isInstanceOf(AccessDeniedException.class);

        verify(bookingRepo, never()).save(any());
    }

    @Test
    void thePlatformAdministratorStillCan() {
        BusinessRule rule = BusinessRule.builder().community(society()).build();
        when(ruleRepo.findById(5L)).thenReturn(Optional.of(rule));
        signIn("ROLE_SUPER_ADMIN");

        rules.deleteRule(5L, null);

        verify(ruleRepo).save(rule);
    }

    private static Community society() {
        return Community.builder().id(1L).name("Society").build();
    }

    private static void signIn(String authority) {
        UserPrincipal principal = new UserPrincipal(3L, "a@example.com", "n/a",
                List.of(new SimpleGrantedAuthority(authority)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }
}
