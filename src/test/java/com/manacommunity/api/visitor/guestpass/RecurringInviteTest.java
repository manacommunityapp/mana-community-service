package com.manacommunity.api.visitor.guestpass;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.gate.ops.GateTestUsers;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecurringInviteTest {

    private final GuestEntryPassRepository passes = mock(GuestEntryPassRepository.class);
    private final GuestEntryScanRepository scans = mock(GuestEntryScanRepository.class);
    private final GuestEntryPassService service = new GuestEntryPassService(passes, scans, mock(AppUserRepository.class));
    private final AppUser guard = GateTestUsers.user(2, "SECURITY", 5);
    private final LocalDateTime noon = LocalDate.of(2026, 12, 7).atTime(12, 0);

    private GuestEntryPass recurring(String seed, int perDay) {
        return GuestEntryPass.builder().id(1L).communityId(5L).residentId(9L).guestName("Cook")
                .validFrom(noon.minusDays(30)).validUntil(noon.plusDays(30)).maxEntries(perDay)
                .passCode("PERMCODE").status("ACTIVE").recurring(true).dailySeed(seed).build();
    }

    @Test
    @DisplayName("the code is six digits, steady within a day and different on another")
    void codeChangesDaily() {
        String today = DailyCode.of("seed-a", noon.toLocalDate());
        assertThat(today).matches("[0-9]{6}");
        assertThat(DailyCode.of("seed-a", noon.toLocalDate())).isEqualTo(today);
        assertThat(DailyCode.of("seed-a", noon.toLocalDate().plusDays(1))).isNotEqualTo(today);
        assertThat(DailyCode.of("seed-b", noon.toLocalDate())).isNotEqualTo(today);
    }

    @Test
    @DisplayName("a guard admits a recurring guest with today's code, up to the daily limit")
    void admitsWithTodaysCode() {
        GuestEntryPass pass = recurring("seed-a", 1);
        when(passes.findByCommunityIdAndRecurringTrueAndStatus(5L, "ACTIVE")).thenReturn(List.of(pass));
        when(passes.save(any())).thenAnswer(call -> call.getArgument(0));
        String code = DailyCode.of("seed-a", noon.toLocalDate());

        when(scans.countByPassIdAndScannedAtBetween(anyLong(), any(), any())).thenReturn(0L);
        GuestEntryPass admitted = service.admit(guard, code, "Main", noon);
        assertThat(admitted.getStatus()).isEqualTo("ACTIVE");
        assertThat(admitted.getUsedEntries()).isEqualTo(1);

        when(scans.countByPassIdAndScannedAtBetween(anyLong(), any(), any())).thenReturn(1L);
        assertThatThrownBy(() -> service.admit(guard, code, "Main", noon)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("used up");
    }

    @Test
    @DisplayName("yesterday's code and the permanent pass code do not work")
    void oldCodesAreRefused() {
        GuestEntryPass pass = recurring("seed-a", 3);
        when(passes.findByCommunityIdAndRecurringTrueAndStatus(5L, "ACTIVE")).thenReturn(List.of(pass));
        when(passes.findByCommunityIdAndPassCode(5L, "PERMCODE")).thenReturn(Optional.of(pass));

        String yesterday = DailyCode.of("seed-a", noon.toLocalDate().minusDays(1));
        assertThatThrownBy(() -> service.admit(guard, yesterday, "Main", noon)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.admit(guard, "PERMCODE", "Main", noon)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("today's six-digit code");
    }

    @Test
    @DisplayName("an ordinary pass still uses its pass code and runs out")
    void ordinaryPassUnchanged() {
        GuestEntryPass pass = GuestEntryPass.builder().id(2L).communityId(5L).residentId(9L).guestName("Guest")
                .validFrom(noon.minusDays(1)).validUntil(noon.plusDays(1)).maxEntries(1).passCode("ABCD2345")
                .status("ACTIVE").build();
        when(passes.findByCommunityIdAndPassCode(5L, "ABCD2345")).thenReturn(Optional.of(pass));
        when(passes.save(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.admit(guard, "abcd2345", "Main", noon).getStatus()).isEqualTo("USED");
    }

    @Test
    @DisplayName("only a recurring pass has a code for today")
    void todayCode() {
        assertThat(service.todayCode(recurring("seed-a", 1), noon.toLocalDate())).isEqualTo(DailyCode.of("seed-a", noon.toLocalDate()));
        assertThat(service.todayCode(GuestEntryPass.builder().build(), noon.toLocalDate())).isNull();
    }
}
