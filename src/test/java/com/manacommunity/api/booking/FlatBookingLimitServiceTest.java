package com.manacommunity.api.booking;

import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.booking.service.FlatBookingLimitService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlatBookingLimitServiceTest {

    private final ResourceBookingRepository bookings = mock(ResourceBookingRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final FlatBookingLimitService service =
            new FlatBookingLimitService(bookings, mock(FlatMembershipRepository.class), users);

    private static AppUser member(long id, String tower, Community community) {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(id);
        when(user.getFlatNo()).thenReturn("101");
        when(user.getTower()).thenReturn(tower);
        when(user.getCommunity()).thenReturn(community);
        return user;
    }

    @Test
    @DisplayName("a booking by one member counts against the whole flat, not the same number in another tower")
    void limitIsPerFlat() {
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(1L);
        AppUser booker = member(1, "A", community);
        AppUser spouse = member(2, "A", community);
        AppUser otherTower = member(3, "B", community);
        when(users.findByCommunityIdAndFlatNoQuery(1L, "101")).thenReturn(List.of(booker, spouse, otherTower));
        Resource hall = mock(Resource.class);
        when(hall.getId()).thenReturn(7L);
        when(hall.getName()).thenReturn("Hall");
        when(hall.getMaxActiveBookingsPerFlat()).thenReturn(1);
        when(bookings.countByResourceIdAndBookedByIdInAndStatusIn(eq(7L),
                argThat(ids -> Set.copyOf(ids).equals(Set.of(1L, 2L))), anyCollection())).thenReturn(1L);

        assertThatThrownBy(() -> service.requireRoom(hall, booker, LocalDate.of(2026, 12, 10)))
                .isInstanceOf(IllegalStateException.class);

        Resource open = mock(Resource.class);
        assertThatCode(() -> service.requireRoom(open, booker, LocalDate.of(2026, 12, 10))).doesNotThrowAnyException();
    }
}
