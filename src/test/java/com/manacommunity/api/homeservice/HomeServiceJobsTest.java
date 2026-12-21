package com.manacommunity.api.homeservice;

import java.util.Map;
import com.manacommunity.api.notification.AppPush;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.homeservice.dto.HomeServiceBookingRequest;
import com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException;
import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;
import com.manacommunity.api.homeservice.model.entity.HomeServiceWorkerEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingType;
import com.manacommunity.api.homeservice.model.enums.HomeServiceVerificationStatus;
import com.manacommunity.api.homeservice.repository.*;
import com.manacommunity.api.homeservice.service.HomeServiceBookingService;
import com.manacommunity.api.homeservice.service.HomeServiceWorkerService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.visitor.service.GatePhotoStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("Home service jobs")
class HomeServiceJobsTest {

    private static final String SOCIETY = "1";
    private static final String RESIDENT = "10";
    private static final String TECHNICIAN = "20";
    private static final String PIN = "004217";
    private static final String PHOTO = "data:image/jpeg;base64,AAAA";

    private final HomeServiceBookingRepository bookings = mock(HomeServiceBookingRepository.class);
    private final HomeServiceWorkerRepository workers = mock(HomeServiceWorkerRepository.class);
    private final WorkerFlatAssignmentRepository assignments = mock(WorkerFlatAssignmentRepository.class);
    private final GatePhotoStore photos = mock(GatePhotoStore.class);
    private final AppPush push = mock(AppPush.class);
    private final HomeServiceBookingService service = new HomeServiceBookingService(bookings, assignments, workers, photos, push);

    private final HomeServiceWorkerEntity worker = HomeServiceWorkerEntity.builder().id("w1").communityId(SOCIETY)
            .userId(TECHNICIAN).displayName("Raju").primaryPhone("9000000020")
            .verificationStatus(HomeServiceVerificationStatus.VERIFIED).build();
    private HomeServiceBookingEntity booking;

    @BeforeEach
    void setUp() {
        TenantContext.setTenant(1L, 1L);
        booking = HomeServiceBookingEntity.builder().id("b1").communityId(SOCIETY).residentUserId(RESIDENT).flatNumber("A-101")
                .workerId("w1").categoryId("PLUMBING").startDate(LocalDate.now()).startTime(LocalTime.of(9, 0))
                .endTime(LocalTime.of(12, 0)).status(CONFIRMED).completionOtp(PIN).build();
        when(bookings.findById("b1")).thenReturn(Optional.of(booking));
        when(bookings.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(workers.findById("w1")).thenReturn(Optional.of(worker));
        when(workers.findAllById(any())).thenReturn(List.of(worker));
        when(photos.keepAs(anyString(), any(), anyString(), anyString())).thenReturn("/api/files/1");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private JsonNode json(String viewer) {
        return new ObjectMapper().registerModule(new JavaTimeModule()).valueToTree(service.view(booking, viewer));
    }

    @Test
    @DisplayName("Only the resident sees the PIN, and only while the job is open")
    void pinIsForTheResident() {
        assertThat(json(RESIDENT).get("completionOtp").asText()).isEqualTo(PIN);
        assertThat(json(RESIDENT).get("phone").asText()).isEqualTo("9000000020");
        assertThat(json(RESIDENT).get("flatNumber").asText()).isEqualTo("A-101");
        assertThat(json(RESIDENT).get("providerName").asText()).isEqualTo("Raju");

        assertThat(json(TECHNICIAN).toString()).doesNotContain(PIN).doesNotContain("completionAttempts");
        assertThat(json("99").toString()).doesNotContain(PIN);
        booking.setStatus(COMPLETED);
        assertThat(json(RESIDENT).toString()).doesNotContain(PIN);
    }

    @Test
    @DisplayName("A technician sees the jobs given to them, and anyone else sees none")
    void assignedJobs() {
        when(workers.findByUserIdAndCommunityId(TECHNICIAN, SOCIETY)).thenReturn(List.of(worker));
        when(bookings.findByWorkerIdInAndCommunityIdOrderByStartDateAscStartTimeAsc(List.of("w1"), SOCIETY)).thenReturn(List.of(booking));

        assertThat(service.getAssignedJobs(TECHNICIAN, SOCIETY)).containsExactly(booking);
        assertThat(service.getAssignedJobs(RESIDENT, SOCIETY)).isEmpty();
    }

    @Test
    @DisplayName("A job needs the right PIN and a photo of the finished work")
    void needsPinAndPhoto() {
        assertThatThrownBy(() -> service.completeWithPhoto("b1", PIN, null, null, TECHNICIAN, SOCIETY)).hasMessageContaining("photo");
        assertThatThrownBy(() -> service.completeWithPhoto("b1", PIN, null, "https://example.test/stock.jpg", TECHNICIAN, SOCIETY)).hasMessageContaining("photo");
        assertThat(booking.getCompletionAttempts()).isZero();
        assertThatThrownBy(() -> service.completeWithPhoto("b1", null, null, PHOTO, TECHNICIAN, SOCIETY)).hasMessageContaining("PIN");
        verify(photos, never()).keepAs(any(), any(), any(), any());
        assertThat(booking.getStatus()).isEqualTo(CONFIRMED);

        service.completeWithPhoto("b1", PIN, PHOTO, PHOTO, TECHNICIAN, SOCIETY);
        assertThat(booking.getStatus()).isEqualTo(COMPLETED);
        assertThat(booking.getAfterPhotoUrl()).isEqualTo("/api/files/1");
        assertThat(booking.getCompletedAt()).isNotNull();
        verify(push).send(eq(10L), eq("community"), eq("Home service completed"), argThat(text -> !text.contains(PIN)), any());
        verify(photos, times(2)).keepAs(PHOTO, 20L, HomeServiceBookingService.PHOTO_PREFIX, "home-service-photos");
    }

    @Test
    @DisplayName("Guessing the PIN stops after five tries, until the resident gets a new one")
    void limitsGuesses() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.completeWithOtp("b1", "111111", TECHNICIAN, SOCIETY)).hasMessageContaining("not right");
        }
        assertThatThrownBy(() -> service.completeWithOtp("b1", PIN, TECHNICIAN, SOCIETY)).hasMessageContaining("Too many");

        assertThatThrownBy(() -> service.issueNewPin("b1", TECHNICIAN, SOCIETY)).isInstanceOf(AccessDeniedException.class);
        String fresh = service.issueNewPin("b1", RESIDENT, SOCIETY).getCompletionOtp();
        assertThat(fresh).matches("\\d{6}");
        assertThat(service.completeWithOtp("b1", fresh, TECHNICIAN, SOCIETY).getStatus()).isEqualTo(COMPLETED);
    }

    @Test
    @DisplayName("Only the assigned technician can complete, and only an accepted job")
    void whoCanComplete() {
        assertThatThrownBy(() -> service.completeWithOtp("b1", PIN, RESIDENT, SOCIETY)).isInstanceOf(AccessDeniedException.class);
        booking.setStatus(REQUESTED);
        assertThatThrownBy(() -> service.completeWithOtp("b1", PIN, TECHNICIAN, SOCIETY)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @CsvSource({"REQUESTED,CONFIRMED", "REQUESTED,REJECTED", "CONFIRMED,IN_PROGRESS", "IN_PROGRESS,CANCELLED_BY_WORKER"})
    void technicianMay(HomeServiceBookingStatus from, HomeServiceBookingStatus to) {
        booking.setStatus(from);
        assertThat(service.updateBookingStatus("b1", to, null, SOCIETY, TECHNICIAN, false).getStatus()).isEqualTo(to);
    }

    @ParameterizedTest
    @CsvSource({"COMPLETED,CONFIRMED", "REQUESTED,IN_PROGRESS", "CANCELLED_BY_RESIDENT,CONFIRMED"})
    void technicianMayNot(HomeServiceBookingStatus from, HomeServiceBookingStatus to) {
        booking.setStatus(from);
        assertThatThrownBy(() -> service.updateBookingStatus("b1", to, null, SOCIETY, TECHNICIAN, false)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Nobody but an admin can skip the PIN by setting a job to completed")
    void noShortcutToCompleted() {
        for (String who : List.of(TECHNICIAN, RESIDENT)) {
            assertThatThrownBy(() -> service.updateBookingStatus("b1", COMPLETED, null, SOCIETY, who, false)).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    @DisplayName("A resident can cancel until work starts")
    void residentCancels() {
        booking.setStatus(IN_PROGRESS);
        assertThatThrownBy(() -> service.updateBookingStatus("b1", CANCELLED_BY_RESIDENT, null, SOCIETY, RESIDENT, false)).isInstanceOf(IllegalStateException.class);
        booking.setStatus(CONFIRMED);
        assertThat(service.updateBookingStatus("b1", CANCELLED_BY_RESIDENT, null, SOCIETY, RESIDENT, false).getStatus()).isEqualTo(CANCELLED_BY_RESIDENT);
        verify(push).send(eq(20L), eq("field"), eq("Job cancelled by the resident"), contains("Plumbing on"), eq(Map.of("type", "HOME_SERVICE_JOB", "bookingId", "b1")));
        verify(push, never()).send(eq(10L), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A booking keeps the chosen day and time, and clashes are checked only for that day")
    void booksTheChosenDay() {
        HomeServiceBookingRequest request = new HomeServiceBookingRequest();
        request.setCommunityId(SOCIETY);
        request.setResidentUserId(RESIDENT);
        request.setFlatNumber("A-101");
        request.setWorkerId("w1");
        request.setCategoryId("PLUMBING");
        request.setBookingType(HomeServiceBookingType.ONE_TIME);
        LocalDate day = LocalDate.now().plusDays(3);
        request.setStartDate(day);
        request.setStartTime(LocalTime.of(15, 0));
        request.setEndTime(LocalTime.of(19, 0));

        HomeServiceBookingEntity saved = service.createBooking(request);
        assertThat(saved.getStartDate()).isEqualTo(day);
        assertThat(saved.getStatus()).isEqualTo(REQUESTED);
        verify(push).send(eq(20L), eq("field"), eq("New home service job"), eq("Plumbing on " + day + " at 15:00, flat A-101"), any());
        verify(bookings).findConflictingBookings("w1", day, day, LocalTime.of(15, 0), LocalTime.of(19, 0));

        request.setStartDate(LocalDate.now().minusDays(1));
        assertThatThrownBy(() -> service.createBooking(request)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("An admin links a technician to a login in the same society only")
    void linksAccount() {
        AppUserRepository users = mock(AppUserRepository.class);
        WorkerServiceSkillRepository skills = mock(WorkerServiceSkillRepository.class);
        HomeServiceWorkerService workerService = new HomeServiceWorkerService(workers, skills,
                mock(WorkerAvailabilitySlotRepository.class), assignments, mock(HomeServiceCategoryRepository.class), users);
        when(workers.save(any())).thenAnswer(inv -> inv.getArgument(0));
        AppUser here = AppUser.builder().id(30L).fullName("Raju K").community(Community.builder().id(1L).build()).build();
        when(users.findByPhone("9000000030")).thenReturn(Optional.of(here));
        when(users.findByPhone("9000000040")).thenReturn(Optional.of(
                AppUser.builder().id(40L).community(Community.builder().id(2L).build()).build()));
        when(users.findAllById(eq(List.of(30L)))).thenReturn(List.of(here));

        assertThat(workerService.linkAccount("w1", "9000000030", SOCIETY).accountName()).isEqualTo("Raju K");
        assertThat(worker.getUserId()).isEqualTo("30");
        assertThatThrownBy(() -> workerService.linkAccount("w1", "9000000040", SOCIETY)).isInstanceOf(HomeServiceNotFoundException.class);
        assertThat(workerService.linkAccount("w1", " ", SOCIETY).accountName()).isNull();
        assertThat(worker.getUserId()).isNull();
    }
}
