package com.manacommunity.api.unit.service;

import com.manacommunity.api.jobs.entity.Job;
import com.manacommunity.api.jobs.entity.JobApplication;
import com.manacommunity.api.jobs.repository.JobApplicationRepository;
import com.manacommunity.api.jobs.repository.JobRepository;
import com.manacommunity.api.jobs.service.JobService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.GeneratorAsset;
import com.manacommunity.api.model.GeneratorRunLog;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.GeneratorMaintenanceService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.watchlist.entity.WatchlistEntry;
import com.manacommunity.api.watchlist.repository.WatchlistRepository;
import com.manacommunity.api.watchlist.service.WatchlistService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Jobs, generator runs and the security watchlist")
class JobsGeneratorWatchlistTest {

    private static AppUser user(long id) {
        return AppUser.builder().id(id).fullName("User " + id).flatNo("A-" + id).community(Community.builder().id(1L).build()).build();
    }

    @Nested
    @DisplayName("Jobs")
    class Jobs {
        private final JobRepository jobs = mock(JobRepository.class);
        private final JobApplicationRepository apps = mock(JobApplicationRepository.class);
        private final JobService service = new JobService(jobs, apps);
        private final AppUser poster = user(1), applicant = user(2);
        private final Job job = Job.builder().id(5L).title("Driver").postedBy(poster).status(Job.JobStatus.ACTIVE)
                .jobType(Job.JobType.values()[0]).build();
        private final JobApplication application = JobApplication.builder().id(9L).job(job).applicant(applicant).build();

        @Test
        @DisplayName("Only the poster sees applications and accepts or rejects; the applicant can withdraw only while pending")
        void flow() {
            when(jobs.findById(5L)).thenReturn(Optional.of(job));
            when(apps.findByJobId(5L)).thenReturn(List.of(application));
            when(apps.findById(9L)).thenReturn(Optional.of(application));
            when(apps.save(any())).thenAnswer(i -> i.getArgument(0));
            when(apps.findByJobIdAndApplicantId(5L, 2L)).thenReturn(Optional.of(application));

            assertThatThrownBy(() -> service.applicationsFor(5L, 2L)).isInstanceOf(AccessDeniedException.class);
            var list = service.applicationsFor(5L, 1L);
            assertThat(list).hasSize(1);
            assertThat(list.get(0).applicantFlat()).isEqualTo("A-2");
            assertThat(list.get(0).status()).isEqualTo("PENDING");

            assertThat(service.decide(5L, 9L, 1L, true).status()).isEqualTo("ACCEPTED");
            assertThatThrownBy(() -> service.withdraw(5L, applicant)).isInstanceOf(IllegalStateException.class);

            application.setStatus("PENDING");
            service.withdraw(5L, applicant);
            verify(apps).delete(application);
        }
    }

    @Nested
    @DisplayName("Generator live runs")
    class Generators {
        private final GeneratorAssetRepository assets = mock(GeneratorAssetRepository.class);
        private final GeneratorRunLogRepository runs = mock(GeneratorRunLogRepository.class);
        private final GeneratorMaintenanceService service = new GeneratorMaintenanceService(assets, runs,
                mock(GeneratorServiceRecordRepository.class), mock(GeneratorFuelRefillRepository.class), mock(GeneratorAmcContractRepository.class));
        private final GeneratorAsset dg = GeneratorAsset.builder().id(3L).communityId(1L).name("DG-1")
                .currentFuelLiters(new BigDecimal("400")).fuelTankCapacityLiters(new BigDecimal("500"))
                .totalRunHours(BigDecimal.TEN).status("STANDBY").build();

        @Test
        @DisplayName("A run started on one phone is stopped with real readings and logged; it cannot start twice")
        void startStop() {
            when(assets.findByCommunityIdAndId(1L, 3L)).thenReturn(Optional.of(dg));
            when(assets.save(any())).thenAnswer(i -> i.getArgument(0));
            when(runs.save(any())).thenAnswer(i -> i.getArgument(0));

            service.startRun(1L, 3L, "BESCOM outage", "Ravi");
            assertThat(dg.getStatus()).isEqualTo("RUNNING");
            assertThat(dg.getRunStartFuelLiters()).isEqualByComparingTo("400");
            assertThatThrownBy(() -> service.startRun(1L, 3L, null, null)).isInstanceOf(IllegalStateException.class);

            dg.setRunStartedAt(LocalDateTime.now().minusHours(2));
            assertThatThrownBy(() -> service.stopRun(1L, 3L, new BigDecimal("600"), BigDecimal.ONE, null)).isInstanceOf(IllegalArgumentException.class);
            GeneratorRunLog log = service.stopRun(1L, 3L, new BigDecimal("360"), new BigDecimal("120"), null);
            assertThat(log.getDieselConsumedLiters()).isEqualByComparingTo("40");
            assertThat(log.getReason()).isEqualTo("BESCOM outage");
            assertThat(log.getOperatorName()).isEqualTo("Ravi");
            assertThat(dg.getStatus()).isEqualTo("STANDBY");
            assertThat(dg.getRunStartedAt()).isNull();
            assertThat(dg.getCurrentFuelLiters()).isEqualByComparingTo("360");
        }

        @Test
        @DisplayName("Telemetry cannot put a generator on load or record impossible readings")
        void telemetry() {
            when(assets.findByCommunityIdAndId(1L, 3L)).thenReturn(Optional.of(dg));
            when(assets.save(any())).thenAnswer(i -> i.getArgument(0));
            assertThatThrownBy(() -> service.updateTelemetry(1L, 3L, null, "RUNNING", null, null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.updateTelemetry(1L, 3L, new BigDecimal("900"), null, null, null)).isInstanceOf(IllegalArgumentException.class);
            service.updateTelemetry(1L, 3L, new BigDecimal("250"), "MAINTENANCE", new BigDecimal("12.4"), 70);
            assertThat(dg.getStatus()).isEqualTo("MAINTENANCE");
            assertThat(dg.getCoolantTempCelsius()).isEqualTo(70);
        }
    }

    @Test
    @DisplayName("Watchlist lookup matches vehicle numbers and phones however they are typed")
    void watchlist() {
        WatchlistRepository repo = mock(WatchlistRepository.class);
        WatchlistService service = new WatchlistService(repo);
        WatchlistEntry car = WatchlistEntry.builder().vehicleNumber("TS 09 AB 1234").status("ACTIVE").build();
        WatchlistEntry person = WatchlistEntry.builder().name("Ramesh K").phone("+91 98480 22338").status("ACTIVE").build();
        WatchlistEntry cleared = WatchlistEntry.builder().vehicleNumber("TS09AB1234").status("CLEARED").build();
        when(repo.findByCommunityIdAndStatusNot(1L, "REMOVED")).thenReturn(List.of(car, person, cleared));
        assertThat(service.check(user(1), "ts09ab-1234")).containsExactly(car);
        assertThat(service.check(user(1), "9848022338")).containsExactly(person);
        assertThat(service.check(user(1), "ramesh")).containsExactly(person);
        assertThatThrownBy(() -> service.check(user(1), "ab")).isInstanceOf(IllegalArgumentException.class);
    }
}
