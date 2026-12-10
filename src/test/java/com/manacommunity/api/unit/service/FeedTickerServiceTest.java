package com.manacommunity.api.unit.service;

import com.manacommunity.api.dto.FeedTickerResponse;
import com.manacommunity.api.dto.NotificationSummaryResponse;
import com.manacommunity.api.events.dto.EventTickerView;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.NotificationRepository;
import com.manacommunity.api.service.FeedTickerService;
import com.manacommunity.api.sports.dto.TournamentTickerView;
import com.manacommunity.api.sports.model.SportsEventStatus;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("FeedTickerService")
class FeedTickerServiceTest {

    @Mock EventCommunityRepository eventCommunityRepository;
    @Mock SportsTournamentRepository sportsTournamentRepository;
    @Mock NotificationRepository notificationRepository;

    @InjectMocks FeedTickerService service;

    @Test
    @DisplayName("scopes ticker queries to community and skips disabled modules")
    void getTicker_skipsDisabledModulesAndReusesCache() {
        Community community = TestDataBuilder.community();
        AppUser user = TestDataBuilder.memberUser();
        user.setCommunity(community);

        EventTickerView evView = mock(EventTickerView.class);
        when(evView.getId()).thenReturn(11L);
        when(evView.getTitle()).thenReturn("Diwali Night");
        when(evView.getType()).thenReturn(EventCommunity.EventType.FESTIVAL);
        when(evView.getStatus()).thenReturn(EventCommunity.EventStatus.PUBLISHED);
        when(evView.getStartDate()).thenReturn(LocalDate.of(2026, 12, 20));
        when(evView.getPriceType()).thenReturn(EventCommunity.PriceType.FREE);

        when(eventCommunityRepository.findTickerEvents(community.getId())).thenReturn(List.of(evView));

        FeedTickerResponse first = service.getTicker(user, true, false, false);
        FeedTickerResponse second = service.getTicker(user, true, false, false);

        assertThat(first.events()).hasSize(1);
        assertThat(first.events().get(0).title()).isEqualTo("Diwali Night");
        assertThat(first.tournaments()).isEmpty();
        assertThat(first.notices()).isEmpty();
        assertThat(second.events()).hasSize(1);

        verify(eventCommunityRepository, times(1)).findTickerEvents(community.getId());
        verifyNoInteractions(sportsTournamentRepository, notificationRepository);
    }

    @Test
    @DisplayName("fetches tournaments and top 5 notices when enabled")
    void getTicker_fetchesTournamentsAndNotices() {
        Community community = TestDataBuilder.community();
        AppUser user = TestDataBuilder.memberUser();
        user.setCommunity(community);

        TournamentTickerView tv = mock(TournamentTickerView.class);
        when(tv.getId()).thenReturn(77L);
        when(tv.getName()).thenReturn("Winter Cup");
        when(tv.getRegistrationStatus()).thenReturn(SportsEventStatus.REGISTRATION_OPEN);
        when(tv.getEventDateStart()).thenReturn(LocalDate.of(2026, 12, 25));

        NotificationSummaryResponse notice = new NotificationSummaryResponse(
                5L, "NOTICE", "NOTICE", "Water Maintenance", "9AM-11AM", null, "/feed", null, null, "HIGH", false, LocalDateTime.now()
        );

        when(sportsTournamentRepository.findTickerTournaments(community.getId())).thenReturn(List.of(tv));
        when(notificationRepository.findSummaryByUserId(eq(user.getId()), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(notice)));

        FeedTickerResponse response = service.getTicker(user, false, true, true);

        assertThat(response.events()).isEmpty();
        assertThat(response.tournaments()).hasSize(1);
        assertThat(response.tournaments().get(0).name()).isEqualTo("Winter Cup");
        assertThat(response.notices()).hasSize(1);
        assertThat(response.notices().get(0).title()).isEqualTo("Water Maintenance");
    }
}
