package com.manacommunity.api.visitor.guestpass;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GuestEntryPassServiceTest {

    @Mock GuestEntryPassRepository passes;
    @Mock GuestEntryScanRepository scans;
    @Mock AppUserRepository users;
    @InjectMocks GuestEntryPassService service;

    private static AppUser guard() {
        AppUser guard = mock(AppUser.class);
        Community community = mock(Community.class);
        lenient().when(community.getId()).thenReturn(1L);
        lenient().when(guard.hasRole(any(String.class))).thenReturn(true);
        lenient().when(guard.getCommunity()).thenReturn(community);
        return guard;
    }

    private GuestEntryPass pass(int max, int used) {
        GuestEntryPass pass = GuestEntryPass.builder().id(3L).communityId(1L).status("ACTIVE")
                .validFrom(LocalDateTime.now().minusHours(1)).validUntil(LocalDateTime.now().plusHours(1))
                .maxEntries(max).usedEntries(used).build();
        when(passes.findByCommunityIdAndPassCode(1L, "ABC")).thenReturn(Optional.of(pass));
        return pass;
    }

    @Test
    @DisplayName("the last permitted entry uses the pass up")
    void lastEntryUsesPass() {
        GuestEntryPass pass = pass(2, 1);
        when(passes.save(pass)).thenReturn(pass);

        service.admit(guard(), "abc", "Main", LocalDateTime.now());

        assertThat(pass.getUsedEntries()).isEqualTo(2);
        assertThat(pass.getStatus()).isEqualTo("USED");
    }

    @Test
    @DisplayName("a pass outside its window admits nobody")
    void rejectsOutsideWindow() {
        pass(2, 0);

        assertThatThrownBy(() -> service.admit(guard(), "ABC", "Main", LocalDateTime.now().plusDays(1)))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("a bare end date lasts the whole day")
    void parsesDates() {
        assertThat(GuestEntryPassService.parse("2026-12-05", true)).isEqualTo(LocalDateTime.of(2026, 12, 5, 23, 59, 59));
        assertThat(GuestEntryPassService.parse("2026-12-05T10:30", false)).isEqualTo(LocalDateTime.of(2026, 12, 5, 10, 30));
    }
}
