package com.manacommunity.api.parking;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.parking.entity.ParkingSlot;
import com.manacommunity.api.parking.service.ParkingSlotService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ParkingFlatLimitTest {

    AppUser person(String flat) {
        AppUser u = mock(AppUser.class);
        when(u.getFlatNo()).thenReturn(flat);
        return u;
    }

    ParkingSlot held(String flat) {
        return ParkingSlot.builder().assignedTo(person(flat)).status(ParkingSlot.SlotStatus.OCCUPIED).build();
    }

    @Test
    void aFlatAtTheLimitCannotTakeAnother_countingEveryoneOnThatFlat() {
        List<ParkingSlot> occupied = List.of(held("A-1"), held(" a-1 "), held("B-2"));
        assertThatThrownBy(() -> ParkingSlotService.assertWithinFlatLimit(2, occupied, person("A-1")))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("allows 2 per flat");
        assertThatCode(() -> ParkingSlotService.assertWithinFlatLimit(2, occupied, person("B-2"))).doesNotThrowAnyException();
    }

    @Test
    void noLimitOrNoFlatMeansNoCheck() {
        List<ParkingSlot> occupied = List.of(held("A-1"), held("A-1"), held("A-1"));
        assertThatCode(() -> ParkingSlotService.assertWithinFlatLimit(null, occupied, person("A-1"))).doesNotThrowAnyException();
        assertThatCode(() -> ParkingSlotService.assertWithinFlatLimit(1, occupied, person(" "))).doesNotThrowAnyException();
    }
}
