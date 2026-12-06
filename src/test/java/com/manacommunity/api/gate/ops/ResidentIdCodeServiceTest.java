package com.manacommunity.api.gate.ops;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ServiceDegradedException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ResidentIdCodeServiceTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final ResidentIdCodeService service = new ResidentIdCodeService("test-only-secret-for-the-unit-test", users);
    private final AppUser resident = GateTestUsers.user(11, "RESIDENT", 5);
    private final AppUser guard = GateTestUsers.user(3, "SECURITY", 5);
    private final Instant now = Instant.parse("2026-12-07T10:00:00Z");

    ResidentIdCodeServiceTest() {
        when(resident.getIsActive()).thenReturn(true);
        when(resident.getFlatNo()).thenReturn("A-101");
        when(users.findById(11L)).thenReturn(Optional.of(resident));
    }

    @Test
    @DisplayName("a guard verifies a resident's code in the same society, now and five minutes later")
    void verifies() {
        String code = service.issue(resident, now).code();
        ResidentIdCodeService.Verified who = service.verify(guard, code, now.plusSeconds(60));
        assertThat(who.userId()).isEqualTo(11L);
        assertThat(who.flatNumber()).isEqualTo("A-101");
        assertThat(service.verify(guard, code, now.plusSeconds(400)).userId()).isEqualTo(11L);
    }

    @Test
    @DisplayName("an old, altered or foreign code is refused")
    void refuses() {
        String code = service.issue(resident, now).code();
        assertThatThrownBy(() -> service.verify(guard, code, now.plusSeconds(1000))).hasMessageContaining("expired");
        String[] parts = code.split("[.]");
        String forged = parts[0] + "." + parts[1] + "." + parts[2] + ".0000000000000000aaaa";
        assertThatThrownBy(() -> service.verify(guard, forged, now)).hasMessageContaining("not genuine");
        assertThatThrownBy(() -> service.verify(guard, "hello", now)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.verify(GateTestUsers.user(8, "SECURITY", 99), code, now))
                .hasMessageContaining("not for a resident of this community");
        assertThatThrownBy(() -> service.verify(resident, code, now)).isInstanceOf(UnauthorizedActionException.class);
    }

    @Test
    @DisplayName("a deactivated resident's code is refused")
    void inactive() {
        String code = service.issue(resident, now).code();
        when(resident.getIsActive()).thenReturn(false);
        assertThatThrownBy(() -> service.verify(guard, code, now)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("with no secret configured nothing is issued")
    void failsClosed() {
        ResidentIdCodeService unset = new ResidentIdCodeService("", users);
        assertThatThrownBy(() -> unset.issue(resident, now)).isInstanceOf(ServiceDegradedException.class);
    }
}
