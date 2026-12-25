package com.manacommunity.api.hrm;

import com.manacommunity.api.hrm.dto.AttendanceResponse;
import com.manacommunity.api.hrm.dto.CheckInRequest;
import com.manacommunity.api.hrm.dto.CheckOutRequest;
import com.manacommunity.api.hrm.entity.HrAttendance;
import com.manacommunity.api.hrm.entity.HrAttendanceLog;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.repository.*;
import com.manacommunity.api.hrm.service.HrAttendanceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A punch recorded on the phone while offline keeps its own time when it syncs, once. */
class OfflineAttendancePunchTest {

    private final HrAttendanceRepository attendanceRepo = mock(HrAttendanceRepository.class);
    private final HrAttendanceLogRepository logRepo = mock(HrAttendanceLogRepository.class);
    private final HrAttendanceSessionRepository sessionRepo = mock(HrAttendanceSessionRepository.class);
    private final HrEmployeeRepository empRepo = mock(HrEmployeeRepository.class);
    private final HrEmployeeShiftRepository shiftRepo = mock(HrEmployeeShiftRepository.class);
    private final HrAttendanceService service = new HrAttendanceService(attendanceRepo, logRepo, sessionRepo, empRepo,
            shiftRepo, mock(HrAttendanceCorrectionRepository.class));

    private final HrOrganization org = HrOrganization.builder().id(10L).communityId(5L).build();
    private final HrEmployee emp = HrEmployee.builder().id(101L).organization(org).manaUserId(501L).firstName("Asha").build();

    @BeforeEach
    void setUp() {
        when(empRepo.findByIdAndOrganizationIdWithLock(101L, 10L)).thenReturn(Optional.of(emp));
        when(attendanceRepo.existsByEmployeeIdAndAttendanceDate(eq(101L), any(LocalDate.class))).thenReturn(false);
        when(shiftRepo.findByEmployeeIdAndShiftDate(eq(101L), any(LocalDate.class))).thenReturn(Optional.empty());
        when(attendanceRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(sessionRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(logRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(logRepo.findByOfflinePunchId(anyString())).thenReturn(Optional.empty());
    }

    private CheckInRequest offlineIn(LocalDateTime at, String id) {
        CheckInRequest r = new CheckInRequest();
        r.setSource("GPS");
        r.setLatitude(12.97);
        r.setLongitude(77.59);
        r.setCapturedAt(at);
        r.setOfflinePunchId(id);
        return r;
    }

    @Test
    void anOfflinePunchKeepsTheTimeItWasMade() {
        LocalDateTime at = LocalDateTime.now().minusHours(3).withSecond(0).withNano(0);

        service.checkIn(emp, offlineIn(at, "phone-1-abc"));

        ArgumentCaptor<HrAttendanceLog> log = ArgumentCaptor.forClass(HrAttendanceLog.class);
        verify(logRepo).save(log.capture());
        assertThat(log.getValue().getEventTime()).isEqualTo(at);
        assertThat(log.getValue().getOfflinePunchId()).isEqualTo("phone-1-abc");
        ArgumentCaptor<HrAttendance> day = ArgumentCaptor.forClass(HrAttendance.class);
        verify(attendanceRepo).save(day.capture());
        assertThat(day.getValue().getFirstCheckIn()).isEqualTo(at.toLocalTime());
        assertThat(day.getValue().getAttendanceDate()).isEqualTo(at.toLocalDate());
    }

    @Test
    void aPunchSyncedTwiceIsRecordedOnce() {
        LocalDateTime at = LocalDateTime.now().minusHours(1);
        HrAttendanceLog first = HrAttendanceLog.builder().employee(emp).eventTime(at).offlinePunchId("phone-1-abc").build();
        when(logRepo.findByOfflinePunchId("phone-1-abc")).thenReturn(Optional.of(first));
        when(attendanceRepo.findByEmployeeIdAndAttendanceDate(101L, at.toLocalDate()))
                .thenReturn(Optional.of(HrAttendance.builder().employee(emp).attendanceDate(at.toLocalDate())
                        .firstCheckIn(at.toLocalTime()).build()));

        AttendanceResponse again = service.checkIn(emp, offlineIn(at, "phone-1-abc"));

        assertThat(again).isNotNull();
        verify(logRepo, never()).save(any());
        verify(attendanceRepo, never()).save(any());
    }

    @Test
    void someoneElsesPunchIdIsRefused() {
        HrEmployee other = HrEmployee.builder().id(202L).organization(org).build();
        when(logRepo.findByOfflinePunchId("phone-9")).thenReturn(Optional.of(
                HrAttendanceLog.builder().employee(other).eventTime(LocalDateTime.now()).offlinePunchId("phone-9").build()));

        assertThatThrownBy(() -> service.checkIn(emp, offlineIn(LocalDateTime.now().minusMinutes(10), "phone-9")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("someone else");
    }

    @Test
    void aPunchFromTheFutureOrMoreThanADayOldIsRefused() {
        assertThatThrownBy(() -> service.checkIn(emp, offlineIn(LocalDateTime.now().plusHours(1), "p-f")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("future");
        assertThatThrownBy(() -> service.checkIn(emp, offlineIn(LocalDateTime.now().minusHours(30), "p-o")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("more than a day old");
        verify(logRepo, never()).save(any());
    }

    @Test
    void anOfflineCheckOutCannotBeBeforeTheCheckIn() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime checkedIn = now.minusMinutes(30);
        when(attendanceRepo.findByEmployeeIdAndAttendanceDate(eq(101L), any(LocalDate.class)))
                .thenReturn(Optional.of(HrAttendance.builder().id(1L).employee(emp).attendanceDate(now.toLocalDate())
                        .firstCheckIn(checkedIn.toLocalTime()).build()));
        CheckOutRequest out = new CheckOutRequest();
        out.setSource("GPS");
        out.setCapturedAt(checkedIn.minusMinutes(5));
        out.setOfflinePunchId("p-out");

        // Only meaningful when check-in and the earlier time fall on the same day.
        if (checkedIn.minusMinutes(5).toLocalDate().equals(now.toLocalDate())) {
            assertThatThrownBy(() -> service.checkOut(emp, out))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("earlier than");
        }
    }

    @Test
    void aLivePunchIsUnchanged() {
        CheckInRequest live = new CheckInRequest();
        live.setSource("GPS");
        LocalDateTime before = LocalDateTime.now().minusSeconds(1);

        service.checkIn(emp, live);

        ArgumentCaptor<HrAttendanceLog> log = ArgumentCaptor.forClass(HrAttendanceLog.class);
        verify(logRepo).save(log.capture());
        assertThat(log.getValue().getEventTime()).isAfter(before);
        assertThat(log.getValue().getOfflinePunchId()).isNull();
        verify(logRepo, never()).findByOfflinePunchId(anyString());
    }
}
