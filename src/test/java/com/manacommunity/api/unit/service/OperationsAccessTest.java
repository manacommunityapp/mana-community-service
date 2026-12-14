package com.manacommunity.api.unit.service;

import com.manacommunity.api.communityops.controlroom.OpsControlRoomController;
import com.manacommunity.api.communityops.watchlist.WatchlistEntry;
import com.manacommunity.api.communityops.watchlist.WatchlistEntryRepository;
import com.manacommunity.api.communityops.watchlist.WatchlistService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Arrays;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Operations screens are for staff, one community at a time")
class OperationsAccessTest {

    @Test
    void watchlistsAndReportsRequireAStaffRole() {
        for (Class<?> controller : new Class<?>[] {
                com.manacommunity.api.communityops.watchlist.WatchlistController.class,
                com.manacommunity.api.watchlist.controller.WatchlistController.class}) {
            assertThat(controller.getAnnotation(PreAuthorize.class)).as(controller.getName()).isNotNull();
        }
        assertThat(Arrays.stream(OpsControlRoomController.class.getDeclaredMethods())
                .filter(m -> !m.isSynthetic() && java.lang.reflect.Modifier.isPublic(m.getModifiers())))
                .isNotEmpty()
                .allSatisfy(m -> assertThat(m.getAnnotation(PreAuthorize.class)).as(m.getName()).isNotNull());
    }

    @Test
    void anotherCommunitysWatchlistEntryCannotBeRemoved() {
        WatchlistEntryRepository repo = mock(WatchlistEntryRepository.class);
        WatchlistEntry entry = WatchlistEntry.builder().communityId(1L).active(true).build();
        when(repo.findById(5L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> new WatchlistService(repo).deactivate(5L, 9L, 2L))
                .isInstanceOf(AccessDeniedException.class);
        verify(repo, never()).save(entry);

        new WatchlistService(repo).deactivate(5L, 9L, 1L);
        verify(repo).save(entry);
    }
}
