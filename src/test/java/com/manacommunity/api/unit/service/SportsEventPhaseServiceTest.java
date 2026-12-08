package com.manacommunity.api.unit.service;

import com.manacommunity.api.sports.dto.SportsEventResponse;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.repository.SportsTournamentConfigRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import com.manacommunity.api.sports.service.SportsEventPhaseService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("SportsEventPhaseService Unit Tests")
class SportsEventPhaseServiceTest {

    @Mock private SportsTournamentConfigRepository configRepo;
    @Mock private SportsTournamentMatchRepository matchRepo;

    @InjectMocks private SportsEventPhaseService phaseService;

    @Test
    @DisplayName("computeOperationalPhase distinguishes draft, reg open, needs schedule, draft schedule, scheduled, running, and completed")
    void computesOperationalPhasesAccurately() {
        var emptySummary = SportsEventResponse.ScheduleSummary.builder().scheduleConfigured(false).build();
        assertThat(phaseService.computeOperationalPhase("DRAFT", false, null, emptySummary)).isEqualTo("NOT_STARTED");
        assertThat(phaseService.computeOperationalPhase("REGISTRATION_OPEN", false, null, emptySummary)).isEqualTo("REGISTRATION_OPEN");
        assertThat(phaseService.computeOperationalPhase("REGISTRATION_CLOSED", false, null, emptySummary)).isEqualTo("NEEDS_SCHEDULE");
        assertThat(phaseService.computeOperationalPhase("REGISTRATION_CLOSED", true, "ACTIVE", emptySummary)).isEqualTo("NEEDS_AUCTION");
        assertThat(phaseService.computeOperationalPhase("REGISTRATION_CLOSED", true, "COMPLETED", emptySummary)).isEqualTo("NEEDS_SCHEDULE");

        var draftMatches = SportsEventResponse.ScheduleSummary.builder()
                .scheduleConfigured(true).totalMatches(4).draftMatches(4).build();
        assertThat(phaseService.computeOperationalPhase("REGISTRATION_CLOSED", false, null, draftMatches)).isEqualTo("SCHEDULE_DRAFT");

        var scheduledMatches = SportsEventResponse.ScheduleSummary.builder()
                .scheduleConfigured(true).totalMatches(4).scheduledMatches(4).build();
        assertThat(phaseService.computeOperationalPhase("REGISTRATION_CLOSED", false, null, scheduledMatches)).isEqualTo("SCHEDULED");

        var runningMatches = SportsEventResponse.ScheduleSummary.builder()
                .scheduleConfigured(true).totalMatches(4).scheduledMatches(2).liveMatches(1).completedMatches(1).build();
        assertThat(phaseService.computeOperationalPhase("LIVE", false, null, runningMatches)).isEqualTo("RUNNING");

        var doneMatches = SportsEventResponse.ScheduleSummary.builder()
                .scheduleConfigured(true).totalMatches(4).completedMatches(4).build();
        assertThat(phaseService.computeOperationalPhase("LIVE", false, null, doneMatches)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("enrichEventResponses attaches batch scheduleSummary and operationalPhase")
    void enrichesEventResponsesInBatch() {
        SportsEvent ev = SportsEvent.builder().id(42L).build();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder()
                .id(7L)
                .event(ev)
                .status(SportsTournamentConfig.TournamentStatus.ACTIVE)
                .build();

        LocalDateTime nextTime = LocalDateTime.of(2026, 12, 10, 9, 0);
        Object[] row = new Object[]{42L, 6L, 0L, 4L, 1L, 1L, nextTime};

        when(configRepo.findByEventIdIn(anyCollection())).thenReturn(List.of(cfg));
        when(matchRepo.summarizeMatchesByEventIds(anyCollection())).thenReturn(List.<Object[]>of(row));

        SportsEventResponse resp = SportsEventResponse.builder()
                .id(42L)
                .status("LIVE")
                .auctionEnabled(false)
                .build();

        phaseService.enrichEventResponses(List.of(resp));

        assertThat(resp.getOperationalPhase()).isEqualTo("RUNNING");
        assertThat(resp.getScheduleSummary()).isNotNull();
        assertThat(resp.getScheduleSummary().isScheduleConfigured()).isTrue();
        assertThat(resp.getScheduleSummary().getConfigId()).isEqualTo(7L);
        assertThat(resp.getScheduleSummary().getTotalMatches()).isEqualTo(6L);
        assertThat(resp.getScheduleSummary().getLiveMatches()).isEqualTo(1L);
        assertThat(resp.getScheduleSummary().getCompletedMatches()).isEqualTo(1L);
        assertThat(resp.getScheduleSummary().getNextMatchAt()).isEqualTo(nextTime);
    }
}
