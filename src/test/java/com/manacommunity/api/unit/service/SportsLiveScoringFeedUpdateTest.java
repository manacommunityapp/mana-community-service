package com.manacommunity.api.unit.service;

import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse.InningsState;
import com.manacommunity.api.sports.dto.SportsMatchDeltaEvent;
import com.manacommunity.api.sports.repository.SportsMatchEventOutboxRepository;
import com.manacommunity.api.sports.scheduler.SportsLiveScoringController;
import com.manacommunity.api.sports.scheduler.SportsLiveScoringService;
import com.manacommunity.api.sports.scheduler.SportsScorerConcurrencySupport;
import com.manacommunity.api.sports.service.SportsFeedCacheService;
import com.manacommunity.api.sports.service.SportsLiveScoreCacheService;
import com.manacommunity.platform.websocket.SportsMatchRedisPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** What the feed's live strip receives after a scoring action. */
class SportsLiveScoringFeedUpdateTest {

    private static final long MATCH = 7L;
    private static final long TEAM_A = 11L;
    private static final long TEAM_B = 22L;

    private final SportsLiveScoringService scoring = mock(SportsLiveScoringService.class);
    private final SportsMatchRedisPublisher publisher = mock(SportsMatchRedisPublisher.class);
    private final SportsFeedCacheService feedCache = mock(SportsFeedCacheService.class);
    private final SportsLiveScoringController controller = new SportsLiveScoringController(
            scoring, mock(SportsLiveScoreCacheService.class), publisher,
            mock(SportsMatchEventOutboxRepository.class), mock(SportsScorerConcurrencySupport.class),
            null, feedCache);

    private static InningsState innings(long battingTeamId, int runs, int wickets, String overs) {
        return new InningsState(battingTeamId, "Side", runs, wickets, overs, "0.00",
                List.of(), List.of(), List.of());
    }

    private SportsMatchDeltaEvent publishWith(int currentInnings, InningsState first, InningsState second) {
        SportsLiveMatchStateResponse state = mock(SportsLiveMatchStateResponse.class);
        when(state.status()).thenReturn("LIVE");
        when(state.currentInnings()).thenReturn(currentInnings);
        when(state.teamAId()).thenReturn(TEAM_A);
        when(state.teamBId()).thenReturn(TEAM_B);
        when(state.innings1()).thenReturn(first);
        when(state.innings2()).thenReturn(second);
        when(scoring.getMatchState(MATCH)).thenReturn(state);

        controller.pause(MATCH, true, null, null);

        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(event.capture(), eq(MATCH));
        return (SportsMatchDeltaEvent) event.getValue();
    }

    @Test
    @DisplayName("Scores stay beside the right team when team B bats first")
    void scoresFollowTheTeamNotTheInningsNumber() {
        SportsMatchDeltaEvent event = publishWith(1,
                innings(TEAM_B, 34, 1, "4.2"), innings(TEAM_A, 0, 0, "0.0"));

        assertEquals("", event.score().teamAScore());
        assertEquals("34/1 (4.2 ov)", event.score().teamBScore());
    }

    @Test
    @DisplayName("Both scores are sent once the chase has started")
    void bothScoresDuringTheChase() {
        SportsMatchDeltaEvent event = publishWith(2,
                innings(TEAM_B, 120, 6, "20.0"), innings(TEAM_A, 8, 0, "1.0"));

        assertEquals("8/0 (1.0 ov)", event.score().teamAScore());
        assertEquals("120/6 (20.0 ov)", event.score().teamBScore());
    }

    @Test
    @DisplayName("The cached feed is cleared before the update is published")
    void feedCacheIsClearedFirst() {
        publishWith(1, innings(TEAM_A, 4, 0, "0.1"), innings(TEAM_B, 0, 0, "0.0"));

        var order = inOrder(feedCache, publisher);
        order.verify(feedCache).invalidateLiveFeed();
        order.verify(publisher).publishEvent(org.mockito.ArgumentMatchers.any(), eq(MATCH));
    }
}
