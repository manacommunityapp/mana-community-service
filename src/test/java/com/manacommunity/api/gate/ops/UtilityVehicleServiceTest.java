package com.manacommunity.api.gate.ops;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UtilityVehicleServiceTest {

    private final UtilityVehicleEntryRepository repo = mock(UtilityVehicleEntryRepository.class);
    private final UtilityVehicleService service = new UtilityVehicleService(repo);
    private final AppUser guard = GateTestUsers.user(3, "SECURITY", 5);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 7, 9, 30);

    private UtilityVehicleService.EntryRequest tanker(String plate) {
        return new UtilityVehicleService.EntryRequest("water_tanker", plate, "Ravi", "9000000002", "Aqua Co", new BigDecimal("12000"), "litres", null, "Main");
    }

    @Test
    @DisplayName("a vehicle is logged in once, then out; the same plate cannot enter twice")
    void entryAndExit() {
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
        UtilityVehicleEntry in = service.logEntry(guard, tanker("ka 05 mm 9999"), now);
        assertThat(in.getVehicleNumber()).isEqualTo("KA05MM9999");
        assertThat(in.getVehicleType()).isEqualTo("WATER_TANKER");

        when(repo.existsByCommunityIdAndVehicleNumberAndExitedAtIsNull(5L, "KA05MM9999")).thenReturn(true);
        assertThatThrownBy(() -> service.logEntry(guard, tanker("KA05MM9999"), now)).hasMessageContaining("already inside");

        in.setId(4L);
        when(repo.findById(4L)).thenReturn(Optional.of(in));
        service.logExit(guard, 4L, now.plusMinutes(40));
        assertThat(in.getExitedAt()).isEqualTo(now.plusMinutes(40));
        assertThatThrownBy(() -> service.logExit(guard, 4L, now.plusHours(2))).hasMessageContaining("already left");
    }

    @Test
    @DisplayName("unknown types, missing plates, negative quantities and non-staff users are refused")
    void validation() {
        assertThatThrownBy(() -> service.logEntry(guard, new UtilityVehicleService.EntryRequest("SPACESHIP", "KA01", null, null, null, null, null, null, null), now))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.logEntry(guard, tanker(" "), now)).hasMessageContaining("vehicle number");
        assertThatThrownBy(() -> service.logEntry(guard, new UtilityVehicleService.EntryRequest("GARBAGE", "KA01", null, null, null, new BigDecimal("-1"), null, null, null), now))
                .hasMessageContaining("negative");
        assertThatThrownBy(() -> service.logEntry(GateTestUsers.user(1, "RESIDENT", 5), tanker("KA01"), now))
                .isInstanceOf(UnauthorizedActionException.class);
    }

    @Test
    @DisplayName("totals count visits and add up quantities by vehicle type")
    void totals() {
        UtilityVehicleEntry a = UtilityVehicleEntry.builder().vehicleType("WATER_TANKER").quantity(new BigDecimal("10000")).build();
        UtilityVehicleEntry b = UtilityVehicleEntry.builder().vehicleType("WATER_TANKER").quantity(new BigDecimal("5000")).build();
        UtilityVehicleEntry c = UtilityVehicleEntry.builder().vehicleType("GARBAGE").build();
        List<UtilityVehicleService.TypeTotal> totals = UtilityVehicleService.totals(List.of(a, b, c));
        assertThat(totals).extracting(UtilityVehicleService.TypeTotal::vehicleType).containsExactly("GARBAGE", "WATER_TANKER");
        assertThat(totals.get(1).visits()).isEqualTo(2);
        assertThat(totals.get(1).quantity()).isEqualByComparingTo("15000");
    }
}
