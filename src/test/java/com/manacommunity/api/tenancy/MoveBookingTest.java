package com.manacommunity.api.tenancy;

import com.manacommunity.api.communityops.move.MoveChecklistCompletionRepository;
import com.manacommunity.api.communityops.move.MoveChecklistItemRepository;
import com.manacommunity.api.communityops.move.MoveRequest;
import com.manacommunity.api.communityops.move.MoveRequestDto;
import com.manacommunity.api.communityops.move.MoveRequestRepository;
import com.manacommunity.api.communityops.move.MoveRequestService;
import com.manacommunity.api.communityops.move.MoveType;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.tenancy.entity.MoveSlot.SlotType;
import com.manacommunity.api.tenancy.repository.MoveSlotRepository;
import com.manacommunity.api.tenancy.service.MoveSlotThrottlingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Booking a move, saved to the real tables. */
class MoveBookingTest extends BaseRepositoryTest {

    private static final LocalDate DAY = LocalDate.now().plusDays(3);

    @Autowired
    private MoveSlotRepository slots;
    @Autowired
    private MoveRequestRepository moves;
    @Autowired
    private MoveChecklistItemRepository items;
    @Autowired
    private MoveChecklistCompletionRepository completions;

    @Test
    void towersWithTheSameNameInTwoSocietiesDoNotShareSlots() {
        MoveSlotThrottlingService service = new MoveSlotThrottlingService(slots);
        book(service, 9001L, 10);
        book(service, 9001L, 12);

        assertThat(service.checkAvailability(9001L, "Tower A", DAY, SlotType.MOVE_IN).available()).isFalse();
        assertThatThrownBy(() -> book(service, 9001L, 14)).hasMessageContaining("already has 2");

        assertThat(service.checkAvailability(9002L, "Tower A", DAY, SlotType.MOVE_IN).slotsUsed()).isZero();
        assertThat(slots.findElevatorBookings(9002L, "Tower A-SVC-1", DAY)).isEmpty();
        book(service, 9002L, 10);
        assertThat(slots.findElevatorBookings(9002L, "Tower A-SVC-1", DAY)).hasSize(1);
    }

    @Test
    void aMoveRequestIsSavedWithItsDates() {
        MoveRequest saved = new MoveRequestService(moves, items, completions).createRequest(9001L, 1L,
                new MoveRequestDto("101", MoveType.MOVE_IN, DAY, LocalTime.NOON, null, null, null));
        moves.flush();

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    private static void book(MoveSlotThrottlingService service, long society, int hour) {
        service.bookSlot(society, "Tower A", "101", null, DAY, LocalTime.of(hour, 0), SlotType.MOVE_IN,
                null, null, null, null);
    }
}
