package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.HrAttendance;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeDocument;
import com.manacommunity.api.hrm.entity.HrEmployeeShift;
import com.manacommunity.api.hrm.enums.AttendanceStatus;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.LeaveApprovalStatus;
import com.manacommunity.api.hrm.enums.ShiftAssignmentStatus;
import com.manacommunity.api.hrm.repository.HrAttendanceRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeDocumentRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeShiftRepository;
import com.manacommunity.api.hrm.repository.HrLeaveRequestRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * Time-based HR reminders: a missed check-in shortly after a shift starts, and documents about to expire.
 * Each reminder is claimed with an atomic update first, so it goes out once even with several servers.
 */
@Slf4j
@Component
public class HrReminderScheduler {

    /** Minutes after shift start plus grace before an employee who hasn't checked in is reminded. */
    static final int MISSED_CHECK_IN_AFTER_MINUTES = 15;

    private static final Set<AttendanceStatus> NOT_EXPECTED = Set.of(
            AttendanceStatus.ON_LEAVE, AttendanceStatus.HOLIDAY, AttendanceStatus.WEEK_OFF);

    private final HrEmployeeShiftRepository shiftRepository;
    private final HrAttendanceRepository attendanceRepository;
    private final HrLeaveRequestRepository leaveRepository;
    private final HrEmployeeDocumentRepository documentRepository;
    private final HrNotifier notifier;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public HrReminderScheduler(HrEmployeeShiftRepository shiftRepository, HrAttendanceRepository attendanceRepository,
                               HrLeaveRequestRepository leaveRepository, HrEmployeeDocumentRepository documentRepository,
                               HrNotifier notifier, @Value("${hrm.notifications.zone:Asia/Kolkata}") String zone) {
        this(shiftRepository, attendanceRepository, leaveRepository, documentRepository, notifier, Clock.system(ZoneId.of(zone)));
    }

    HrReminderScheduler(HrEmployeeShiftRepository shiftRepository, HrAttendanceRepository attendanceRepository,
                        HrLeaveRequestRepository leaveRepository, HrEmployeeDocumentRepository documentRepository,
                        HrNotifier notifier, Clock clock) {
        this.shiftRepository = shiftRepository;
        this.attendanceRepository = attendanceRepository;
        this.leaveRepository = leaveRepository;
        this.documentRepository = documentRepository;
        this.notifier = notifier;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- missed check-in

    @Scheduled(cron = "${hrm.notifications.missed-check-in-cron:0 */15 * * * *}", zone = "${hrm.notifications.zone:Asia/Kolkata}")
    @org.springframework.transaction.annotation.Transactional
    public void remindMissedCheckIns() {
        try {
            int sent = sendMissedCheckInReminders();
            if (sent > 0) log.info("Sent {} missed check-in reminders", sent);
        } catch (RuntimeException e) {
            log.warn("Missed check-in reminders failed: {}", e.getMessage());
        }
    }

    int sendMissedCheckInReminders() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        int sent = 0;
        for (HrEmployeeShift s : shiftRepository.findByShiftDateAndMissedCheckInAlertedAtIsNull(today)) {
            if (!isOverdue(s, now) || !expectedAtWork(s, today)) {
                continue;
            }
            if (shiftRepository.claimMissedCheckInAlert(s.getId(), now) == 1) {
                notifier.notify(s.getEmployee(), HrNotifier.Kind.HR_MISSED_CHECK_IN, "You haven't checked in",
                        "Your " + HrNotices.shiftSummary(s) + " has started. Check in now, or tell your manager if you can't make it.",
                        s.getId());
                sent++;
            }
        }
        return sent;
    }

    /** The shift started (plus grace and a short buffer) and hasn't ended yet. */
    static boolean isOverdue(HrEmployeeShift s, LocalDateTime now) {
        if (s.getShift() == null || s.getShift().getStartTime() == null) return false;
        if (s.getStatus() != null && s.getStatus() != ShiftAssignmentStatus.ASSIGNED) return false;
        int grace = s.getShift().getGracePeriodMinutes() == null ? 0 : s.getShift().getGracePeriodMinutes();
        LocalDateTime start = LocalDateTime.of(s.getShiftDate(), s.getShift().getStartTime());
        LocalDateTime remindAt = start.plusMinutes(grace + (long) MISSED_CHECK_IN_AFTER_MINUTES);
        LocalTime endTime = s.getShift().getEndTime();
        LocalDateTime end = endTime == null ? start.plusHours(8)
                : (endTime.isAfter(s.getShift().getStartTime())
                    ? LocalDateTime.of(s.getShiftDate(), endTime)
                    : LocalDateTime.of(s.getShiftDate().plusDays(1), endTime)); // overnight shift
        return !now.isBefore(remindAt) && now.isBefore(end);
    }

    /** Active, not on approved leave, and with no check-in or day-off status for the date. */
    private boolean expectedAtWork(HrEmployeeShift s, LocalDate date) {
        HrEmployee e = s.getEmployee();
        if (e == null || e.getEmploymentStatus() != EmploymentStatus.ACTIVE) return false;
        HrAttendance att = attendanceRepository.findByEmployeeIdAndAttendanceDate(e.getId(), date).orElse(null);
        if (att != null && (att.getFirstCheckIn() != null || NOT_EXPECTED.contains(att.getAttendanceStatus()))) {
            return false;
        }
        Long orgId = e.getOrganization() != null ? e.getOrganization().getId() : s.getOrganizationId();
        return leaveRepository
                .findByEmployeeIdAndOrganizationIdAndApprovalStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual(
                        e.getId(), orgId, LeaveApprovalStatus.APPROVED, date, date)
                .isEmpty();
    }

    // ---------------------------------------------------------------- document expiry

    @Scheduled(cron = "${hrm.notifications.document-expiry-cron:0 0 9 * * *}", zone = "${hrm.notifications.zone:Asia/Kolkata}")
    @org.springframework.transaction.annotation.Transactional
    public void remindExpiringDocuments() {
        try {
            int sent = sendDocumentExpiryReminders();
            if (sent > 0) log.info("Sent {} document expiry reminders", sent);
        } catch (RuntimeException e) {
            log.warn("Document expiry reminders failed: {}", e.getMessage());
        }
    }

    /** Stage due for a document today: 1 within 30 days, 2 within 7 days, 3 once expired; 0 if none yet. */
    static int stageDue(LocalDate expiry, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, expiry);
        if (days < 0) return 3;
        if (days <= 7) return 2;
        if (days <= 30) return 1;
        return 0;
    }

    int sendDocumentExpiryReminders() {
        LocalDate today = LocalDate.now(clock);
        int sent = 0;
        // Documents that expired more than a week ago when reminders were switched on are not chased.
        List<HrEmployeeDocument> due = documentRepository
                .findByExpiryDateBetweenAndExpiryReminderStageLessThan(today.minusDays(7), today.plusDays(30), 3);
        for (HrEmployeeDocument d : due) {
            int stage = stageDue(d.getExpiryDate(), today);
            int current = d.getExpiryReminderStage() == null ? 0 : d.getExpiryReminderStage();
            if (stage <= current || documentRepository.claimExpiryReminder(d.getId(), stage) != 1) {
                continue;
            }
            HrEmployee e = d.getEmployee();
            if (e == null || e.getEmploymentStatus() != EmploymentStatus.ACTIVE) {
                continue;
            }
            String doc = d.getDocumentName() != null ? d.getDocumentName() : d.getDocumentType();
            String when = stage == 3 ? "expired on " + HrNotices.day(d.getExpiryDate())
                    : "expires on " + HrNotices.day(d.getExpiryDate());
            notifier.notify(e, HrNotifier.Kind.HR_DOCUMENT_EXPIRY, stage == 3 ? "Document expired" : "Document expiring",
                    "Your " + doc + " " + when + ". Please share a renewed copy with HR.", d.getId());
            Long orgId = e.getOrganization() != null ? e.getOrganization().getId() : d.getOrganizationId();
            notifier.notifyAll(notifier.hrStaff(orgId, List.of(e.getManaUserId())), HrNotifier.Kind.HR_DOCUMENT_EXPIRY_REVIEW,
                    "Employee document " + (stage == 3 ? "expired" : "expiring"),
                    HrNotices.name(e) + "'s " + doc + " " + when + ".", d.getId());
            sent++;
        }
        return sent;
    }
}
