package com.manacommunity.api.gate.ops;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MaterialGatePassServiceTest {

    private final MaterialGatePassRepository repo = mock(MaterialGatePassRepository.class);
    private final MaterialGatePassService service = new MaterialGatePassService(repo);
    private final LocalDate today = LocalDate.of(2026, 12, 7);

    private MaterialGatePassService.Request request(String direction, LocalDate date) {
        return new MaterialGatePassService.Request(direction, "Sofa set", "Sofa\nTable", "ka 01 ab 1234", "Raju", "9000000001", date.toString());
    }

    @Test
    @DisplayName("a resident's request waits for the office, then a guard clears it once on its day")
    void requestApproveClear() {
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
        AppUser resident = GateTestUsers.user(1, "RESIDENT", 5);
        AppUser manager = GateTestUsers.user(2, "ADMIN", 5);
        AppUser guard = GateTestUsers.user(3, "SECURITY", 5);

        MaterialGatePass pass = service.request(resident, request("out", today), today);
        assertThat(pass.getStatus()).isEqualTo(MaterialGatePass.Status.REQUESTED);
        assertThat(pass.getDirection()).isEqualTo("OUT");
        assertThat(pass.getVehicleNumber()).isEqualTo("KA01AB1234");
        when(repo.findById(7L)).thenReturn(Optional.of(pass));
        when(repo.findByCommunityIdAndPassCode(5L, pass.getPassCode())).thenReturn(Optional.of(pass));

        assertThatThrownBy(() -> service.clear(guard, pass.getPassCode(), "Main", null, today))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("not approved");
        assertThatThrownBy(() -> service.decide(guard, 7L, true, null)).isInstanceOf(UnauthorizedActionException.class);

        service.decide(manager, 7L, true, "ok");
        assertThat(pass.getStatus()).isEqualTo(MaterialGatePass.Status.APPROVED);
        assertThatThrownBy(() -> service.clear(guard, pass.getPassCode(), "Main", null, today.plusDays(1)))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining(today.toString());

        service.clear(guard, pass.getPassCode().toLowerCase(), "Main", "all items", today);
        assertThat(pass.getStatus()).isEqualTo(MaterialGatePass.Status.CLEARED);
        assertThat(pass.getClearedBy()).isEqualTo("security3");
        assertThatThrownBy(() -> service.clear(guard, pass.getPassCode(), "Main", null, today)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("an office user's own pass is approved at once; past dates and odd directions are refused")
    void managerPassAndValidation() {
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
        AppUser manager = GateTestUsers.user(2, "ADMIN", 5);
        assertThat(service.request(manager, request("IN", today), today).getStatus()).isEqualTo(MaterialGatePass.Status.APPROVED);
        assertThatThrownBy(() -> service.request(manager, request("IN", today.minusDays(1)), today)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.request(manager, request("SIDEWAYS", today), today)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("only the person who asked, or the office, can cancel; another society's pass is not found")
    void cancelAndIsolation() {
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
        AppUser owner = GateTestUsers.user(1, "RESIDENT", 5);
        AppUser neighbour = GateTestUsers.user(4, "RESIDENT", 5);
        AppUser outsider = GateTestUsers.user(6, "ADMIN", 99);
        MaterialGatePass pass = service.request(owner, request("OUT", today), today);
        pass.setId(8L);
        when(repo.findById(8L)).thenReturn(Optional.of(pass));

        assertThatThrownBy(() -> service.cancel(neighbour, 8L)).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.cancel(outsider, 8L)).hasMessageContaining("MaterialGatePass");
        service.cancel(owner, 8L);
        assertThat(pass.getStatus()).isEqualTo(MaterialGatePass.Status.CANCELLED);
    }
}
