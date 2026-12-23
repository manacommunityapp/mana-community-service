package com.manacommunity.api.homeservices.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.homeservices.model.DomesticStaff;
import com.manacommunity.api.homeservices.model.StaffAttendance;
import com.manacommunity.api.homeservices.repository.DomesticStaffRepository;
import com.manacommunity.api.homeservices.repository.StaffAttendanceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.*;

/** A domestic staff member's month at the gate: one entry per day plus totals (resident's staff screen). */
@Service
@RequiredArgsConstructor
public class StaffMonthlyAttendanceService {

    private final DomesticStaffRepository staffRepository;
    private final StaffAttendanceRepository attendanceRepository;

    public record Day(int day, String status, LocalTime checkInTime, LocalTime checkOutTime) {}

    public record Summary(int present, int absent, int onLeave, int notMarked) {}

    public record Month(String staffId, String staffName, int month, int year, List<Day> days, Summary summary) {}

    @Transactional(readOnly = true)
    public Month month(Long communityId, Long staffId, int year, int month) {
        if (month < 1 || month > 12 || year < 2000 || year > 2100) throw new IllegalArgumentException("Give a valid month and year.");
        DomesticStaff staff = staffRepository.findById(staffId)
                .filter(s -> s.getCommunity() != null && Objects.equals(s.getCommunity().getId(), communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Staff", staffId));
        YearMonth ym = YearMonth.of(year, month);
        Map<LocalDate, StaffAttendance> byDate = new HashMap<>();
        for (StaffAttendance a : attendanceRepository.findByStaffIdAndDateBetweenOrderByDateAsc(staffId, ym.atDay(1), ym.atEndOfMonth())) {
            byDate.put(a.getDate(), a);
        }
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        List<Day> days = new ArrayList<>();
        int present = 0, absent = 0, leave = 0, notMarked = 0;
        for (int d = 1; d <= ym.lengthOfMonth(); d++) {
            LocalDate date = ym.atDay(d);
            if (date.isAfter(today)) break;   // future days have nothing to show yet
            StaffAttendance a = byDate.get(date);
            String status = a == null || a.getStatus() == null ? "NOT_MARKED" : a.getStatus().name();
            switch (status) {
                case "CHECKED_IN", "CHECKED_OUT" -> present++;
                case "ABSENT" -> absent++;
                case "ON_LEAVE" -> leave++;
                default -> notMarked++;
            }
            days.add(new Day(d, status, a == null ? null : a.getCheckInTime(), a == null ? null : a.getCheckOutTime()));
        }
        return new Month(String.valueOf(staffId), staff.getName(), month, year, days, new Summary(present, absent, leave, notMarked));
    }
}
