package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.AmenityBlock;
import com.manacommunity.api.booking.entity.BookingInvite;
import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.repository.AmenityBlockRepository;
import com.manacommunity.api.booking.repository.BookingInviteRepository;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.booking.repository.ResourceRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.gate.ops.GateTestUsers;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AmenityAccessTest {

    private final LocalDate today = LocalDate.of(2026, 12, 7);

    private Resource court() {
        Community community = Community.builder().id(5L).build();
        return Resource.builder().id(30L).name("Tennis court").community(community).paymentRequired(true).allowPayLater(true)
                .payLaterHours(48).build();
    }

    // ── pay later ────────────────────────────────────────────────────────

    @Test
    @DisplayName("pay later holds the booking for the amenity's window, but never past an hour before it starts")
    void payLater() {
        Resource court = court();
        LocalDateTime now = LocalDateTime.of(2026, 12, 7, 10, 0);
        assertThat(ResourceBookingService.payLaterDeadline(court, today.plusDays(10), LocalTime.of(18, 0), now)).isEqualTo(now.plusHours(48));
        assertThat(ResourceBookingService.payLaterDeadline(court, today.plusDays(1), LocalTime.of(18, 0), now))
                .isEqualTo(LocalDateTime.of(2026, 12, 8, 17, 0));
        assertThatThrownBy(() -> ResourceBookingService.payLaterDeadline(court, today, LocalTime.of(10, 30), now)).hasMessageContaining("too soon");
        court.setAllowPayLater(false);
        assertThatThrownBy(() -> ResourceBookingService.payLaterDeadline(court, today.plusDays(10), LocalTime.of(18, 0), now))
                .hasMessageContaining("not offered");
        Resource free = court();
        free.setPaymentRequired(false);
        assertThatThrownBy(() -> ResourceBookingService.payLaterDeadline(free, today.plusDays(10), LocalTime.of(18, 0), now))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ── blocks ───────────────────────────────────────────────────────────

    private final AmenityBlockRepository blockRepo = mock(AmenityBlockRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final ResourceRepository resources = mock(ResourceRepository.class);
    private final AmenityBlockService blocks = new AmenityBlockService(blockRepo, users, resources);
    private final AppUser office = GateTestUsers.user(2, "ESTATE_MANAGER", 5);
    private final List<AmenityBlock> storedBlocks = new ArrayList<>();

    private AppUser resident(long id, String flat, String tower) {
        AppUser user = GateTestUsers.user(id, "RESIDENT", 5);
        when(user.getFlatNo()).thenReturn(flat);
        when(user.getTower()).thenReturn(tower);
        when(user.getIsActive()).thenReturn(true);
        return user;
    }

    private void wireBlocks() {
        when(blockRepo.save(any())).thenAnswer(call -> {
            AmenityBlock b = call.getArgument(0);
            if (b.getId() == null) {
                b.setId((long) storedBlocks.size() + 1);
                storedBlocks.add(b);
            }
            return b;
        });
        when(blockRepo.findById(any())).thenAnswer(call -> storedBlocks.stream().filter(b -> b.getId().equals(call.getArgument(0))).findFirst());
        when(blockRepo.findByCommunityIdAndLiftedAtIsNull(5L)).thenAnswer(call -> storedBlocks.stream().filter(b -> b.getLiftedAt() == null).toList());
    }

    @Test
    @DisplayName("a blocked resident is refused with the reason; the block can name one amenity, a date, or the whole flat")
    void blocking() {
        wireBlocks();
        AppUser ravi = resident(10, "A-101", "A");
        AppUser raviWife = resident(11, "A-101", "A");
        AppUser neighbour = resident(12, "A-102", "A");
        when(users.findById(10L)).thenReturn(Optional.of(ravi));
        when(resources.findById(30L)).thenReturn(Optional.of(court()));
        Resource court = court();
        Resource hall = court();
        hall.setId(31L);
        hall.setName("Party hall");

        blocks.block(office, new AmenityBlockService.Input(10L, false, 30L, "Damaged the net", today.plusDays(30).toString()), today);
        assertThatThrownBy(() -> blocks.requireNotBlocked(ravi, court, today)).hasMessageContaining("Damaged the net").hasMessageContaining("until");
        blocks.requireNotBlocked(ravi, hall, today);
        blocks.requireNotBlocked(raviWife, court, today);
        blocks.requireNotBlocked(neighbour, court, today);
        blocks.requireNotBlocked(ravi, court, today.plusDays(31));

        blocks.block(office, new AmenityBlockService.Input(10L, true, null, "Unpaid hall damage", null), today);
        assertThatThrownBy(() -> blocks.requireNotBlocked(raviWife, hall, today)).hasMessageContaining("Unpaid hall damage");
        blocks.requireNotBlocked(neighbour, hall, today);
    }

    @Test
    @DisplayName("lifting a block frees them; only the office blocks, and a reason and a real resident are needed")
    void lifting() {
        wireBlocks();
        AppUser ravi = resident(10, "A-101", "A");
        when(users.findById(10L)).thenReturn(Optional.of(ravi));
        AmenityBlock block = blocks.block(office, new AmenityBlockService.Input(10L, false, null, "Rule breach", null), today);
        assertThatThrownBy(() -> blocks.requireNotBlocked(ravi, court(), today)).isInstanceOf(IllegalStateException.class);
        blocks.lift(office, block.getId());
        blocks.requireNotBlocked(ravi, court(), today);
        assertThatThrownBy(() -> blocks.lift(office, block.getId())).hasMessageContaining("already lifted");

        assertThatThrownBy(() -> blocks.block(ravi, new AmenityBlockService.Input(10L, false, null, "x", null), today)).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> blocks.block(office, new AmenityBlockService.Input(10L, false, null, " ", null), today)).hasMessageContaining("reason");
        assertThatThrownBy(() -> blocks.block(office, new AmenityBlockService.Input(99L, false, null, "x", null), today)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> blocks.block(office, new AmenityBlockService.Input(10L, false, null, "x", today.minusDays(1).toString()), today))
                .hasMessageContaining("past");
    }

    // ── invitations ──────────────────────────────────────────────────────

    private final BookingInviteRepository inviteRepo = mock(BookingInviteRepository.class);
    private final ResourceBookingRepository bookingRepo = mock(ResourceBookingRepository.class);
    private final UnifiedNotificationService notifications = mock(UnifiedNotificationService.class);
    private final BookingInviteService invites = new BookingInviteService(inviteRepo, bookingRepo, users, notifications);

    private ResourceBooking bookingBy(AppUser host, BookingStatus status, LocalDate date) {
        return ResourceBooking.builder().id(77L).resource(court()).bookedBy(host).bookingDate(date).startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 0)).status(status).build();
    }

    @Test
    @DisplayName("a host invites neighbours, each is told, accepts or declines, and the host is told back")
    void inviting() {
        AppUser host = resident(1, "A-1", "A");
        AppUser asha = resident(2, "A-2", "A");
        AppUser ravi = resident(3, "B-3", "B");
        when(bookingRepo.findById(77L)).thenReturn(Optional.of(bookingBy(host, BookingStatus.CONFIRMED, today.plusDays(2))));
        when(users.findById(2L)).thenReturn(Optional.of(asha));
        when(users.findById(3L)).thenReturn(Optional.of(ravi));
        when(asha.getFullName()).thenReturn("Asha");
        List<BookingInvite> stored = new ArrayList<>();
        when(inviteRepo.save(any())).thenAnswer(call -> {
            BookingInvite i = call.getArgument(0);
            if (i.getId() == null) {
                i.setId((long) stored.size() + 1);
                stored.add(i);
            }
            return i;
        });
        when(inviteRepo.findByBookingIdOrderByInvitedAtAsc(77L)).thenAnswer(call -> new ArrayList<>(stored));
        when(inviteRepo.existsByBookingIdAndInviteeId(any(), any())).thenAnswer(call -> stored.stream().anyMatch(i -> i.getInviteeId().equals(call.getArgument(1))));
        when(inviteRepo.findById(any())).thenAnswer(call -> stored.stream().filter(i -> i.getId().equals(call.getArgument(0))).findFirst());

        List<BookingInvite> made = invites.invite(host, 77L, List.of(2L, 3L, 2L, 1L), today);
        assertThat(made).hasSize(2);
        verify(notifications, times(2)).orchestrate(any());
        assertThat(invites.invite(host, 77L, List.of(2L), today)).isEmpty();

        assertThatThrownBy(() -> invites.respond(ravi, made.get(0).getId(), true)).isInstanceOf(ResourceNotFoundException.class);
        BookingInvite accepted = invites.respond(asha, made.get(0).getId(), true);
        assertThat(accepted.getStatus()).isEqualTo(BookingInvite.Status.ACCEPTED);
        verify(notifications, times(3)).orchestrate(any());
        assertThatThrownBy(() -> invites.respond(asha, made.get(0).getId(), false)).hasMessageContaining("already answered");
        assertThat(invites.forBooking(host, 77L)).hasSize(2);
        assertThat(invites.forBooking(asha, 77L)).hasSize(2);
        assertThatThrownBy(() -> invites.forBooking(resident(9, "C-9", "C"), 77L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("only the host invites, only to a booking still to come, never more than twenty")
    void inviteRules() {
        AppUser host = resident(1, "A-1", "A");
        AppUser stranger = resident(4, "D-4", "D");
        when(bookingRepo.findById(77L)).thenReturn(Optional.of(bookingBy(host, BookingStatus.CONFIRMED, today.plusDays(2))));
        assertThatThrownBy(() -> invites.invite(stranger, 77L, List.of(2L), today)).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> invites.invite(host, 77L, List.of(), today)).isInstanceOf(InvalidInputException.class);

        when(bookingRepo.findById(77L)).thenReturn(Optional.of(bookingBy(host, BookingStatus.CANCELLED, today.plusDays(2))));
        assertThatThrownBy(() -> invites.invite(host, 77L, List.of(2L), today)).hasMessageContaining("still to come");
        when(bookingRepo.findById(77L)).thenReturn(Optional.of(bookingBy(host, BookingStatus.CONFIRMED, today.minusDays(1))));
        assertThatThrownBy(() -> invites.invite(host, 77L, List.of(2L), today)).hasMessageContaining("still to come");

        when(bookingRepo.findById(77L)).thenReturn(Optional.of(bookingBy(host, BookingStatus.CONFIRMED, today.plusDays(2))));
        List<BookingInvite> twenty = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            twenty.add(BookingInvite.builder().inviteeId(100L + i).build());
        }
        when(inviteRepo.findByBookingIdOrderByInvitedAtAsc(77L)).thenReturn(twenty);
        AppUser asha = resident(2, "A-2", "A");
        when(users.findById(2L)).thenReturn(Optional.of(asha));
        assertThatThrownBy(() -> invites.invite(host, 77L, List.of(2L), today)).hasMessageContaining("up to 20");
    }
}
