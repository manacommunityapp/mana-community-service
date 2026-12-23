package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeShift;
import com.manacommunity.api.hrm.entity.HrLeaveRequest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;

/** Wording shared by HR notifications. */
final class HrNotices {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);

    private HrNotices() {
    }

    static String name(HrEmployee e) {
        if (e == null) return "an employee";
        String n = ((e.getFirstName() == null ? "" : e.getFirstName()) + " " + (e.getLastName() == null ? "" : e.getLastName())).trim();
        return n.isEmpty() ? "an employee" : n;
    }

    static String day(LocalDate d) {
        return d == null ? "" : d.format(DAY);
    }

    static String time(LocalTime t) {
        return t == null ? "" : t.format(TIME);
    }

    /** "Casual leave, 21 Dec–22 Dec (2 days)". */
    static String leaveSummary(HrLeaveRequest r) {
        String type = r.getLeaveType() != null && r.getLeaveType().getLeaveTypeName() != null
                ? r.getLeaveType().getLeaveTypeName() : "Leave";
        String range = r.getFromDate() != null && r.getFromDate().equals(r.getToDate())
                ? day(r.getFromDate()) : day(r.getFromDate()) + "–" + day(r.getToDate());
        double days = r.getTotalDays() == null ? 0 : r.getTotalDays();
        String count = days == Math.floor(days) ? String.valueOf((long) days) : String.valueOf(days);
        return type + ", " + range + " (" + count + (days == 1 ? " day)" : " days)");
    }

    /** "Morning shift on 24 Dec, 09:00–17:00". */
    static String shiftSummary(HrEmployeeShift s) {
        if (s == null) return "a shift";
        String name = s.getShift() != null && s.getShift().getShiftName() != null ? s.getShift().getShiftName() : "Shift";
        String hours = s.getShift() != null && s.getShift().getStartTime() != null
                ? ", " + time(s.getShift().getStartTime()) + "–" + time(s.getShift().getEndTime()) : "";
        return name + " on " + day(s.getShiftDate()) + hours;
    }

    static String remarks(String text) {
        return text == null || text.isBlank() ? "" : " Note: " + text.trim();
    }

    static String period(Integer month, Integer year) {
        if (month == null || year == null) return "";
        return Month.of(month).getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + year;
    }

    static String rupees(BigDecimal amount) {
        BigDecimal a = amount == null ? BigDecimal.ZERO : amount.setScale(0, RoundingMode.HALF_UP);
        return "₹" + indianGrouping(a.longValue());
    }

    /** 1234567 -> "12,34,567": last three digits, then groups of two (Java's formatters can't do this). */
    static String indianGrouping(long value) {
        String digits = Long.toString(Math.abs(value));
        StringBuilder out = new StringBuilder();
        int n = digits.length();
        if (n <= 3) {
            out.append(digits);
        } else {
            String head = digits.substring(0, n - 3);
            int first = head.length() % 2 == 0 ? 2 : 1;
            out.append(head, 0, first);
            for (int i = first; i < head.length(); i += 2) {
                out.append(',').append(head, i, i + 2);
            }
            out.append(',').append(digits.substring(n - 3));
        }
        return value < 0 ? "-" + out : out.toString();
    }
}
