package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.dto.*;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.AttendanceEventType;
import com.manacommunity.api.hrm.enums.AttendanceStatus;
import com.manacommunity.api.hrm.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class HrAttendanceService {

    private final HrAttendanceRepository attendanceRepository;
    private final HrAttendanceLogRepository attendanceLogRepository;
    private final HrAttendanceSessionRepository attendanceSessionRepository;
    private final HrEmployeeRepository employeeRepository;
    private final HrEmployeeShiftRepository employeeShiftRepository;
    private final HrAttendanceCorrectionRepository correctionRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AttendanceGeofence geofence;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TimeGuardEvaluatorService timeGuardEvaluator;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private HrShiftRepository shiftRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.access.biometric.TrustedBiometricVerifier trustedVerifier;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.access.biometric.BiometricUserEnrollmentRepository biometricEnrollmentRepository;

    @Transactional
    public AttendanceResponse checkIn(HrEmployee employee, CheckInRequest request) {
        return checkIn(employee, request, null);
    }

    /** Supervisor punch: loads the worker inside this transaction (no open session outside it). */
    @Transactional
    public AttendanceResponse checkInFor(Long orgId, Long employeeId, CheckInRequest request, Long recordedByUserId) {
        return checkIn(employeeInOrg(orgId, employeeId), request, recordedByUserId);
    }

    @Transactional
    public AttendanceResponse checkOutFor(Long orgId, Long employeeId, CheckOutRequest request, Long recordedByUserId) {
        return checkOut(employeeInOrg(orgId, employeeId), request, recordedByUserId);
    }

    private HrEmployee employeeInOrg(Long orgId, Long employeeId) {
        return employeeRepository.findById(employeeId)
                .filter(e -> e.getOrganization() != null && orgId.equals(e.getOrganization().getId()))
                .orElseThrow(() -> new IllegalStateException("Employee not found in this organisation"));
    }

    /** recordedByUserId: who recorded the punch when it was not the employee (supervisor punch). */
    @Transactional
    public AttendanceResponse checkIn(HrEmployee employee, CheckInRequest request, Long recordedByUserId) {
        requireSelfie(request.getSource(), request.getSelfieMediaId());
        verifyFieldSelfieIfEnabled(employee, request.getSource(), request.getSelfieBase64(), request.getLatitude(), request.getLongitude());
        requireOnGrounds(employee, request.getSource(), request.getLatitude(), request.getLongitude());
        // P0: pessimistic lock on employee to prevent race conditions
        employeeRepository.findByIdAndOrganizationIdWithLock(employee.getId(), employee.getOrganization().getId())
                .orElseThrow(() -> new IllegalStateException("Employee not found"));

        LocalDateTime now = punchTime(request.getCapturedAt());
        Optional<AttendanceResponse> replay = alreadySynced(employee, request.getOfflinePunchId(), now.toLocalDate());
        if (replay.isPresent()) return replay.get();
        LocalDate today = now.toLocalDate();

        if (timeGuardEvaluator != null) {
            timeGuardEvaluator.evaluateEmployeePunch(
                    employee,
                    request.getDeviceId() != null ? request.getDeviceId() : request.getSource(),
                    request.getLatitude(),
                    request.getLongitude(),
                    now);
        }

        // P0: idempotency — reject if already checked in today
        if (attendanceRepository.existsByEmployeeIdAndAttendanceDate(employee.getId(), today)) {
            throw new IllegalStateException("Already checked in today");
        }

        HrAttendanceLog log = HrAttendanceLog.builder()
                .organizationId(employee.getOrganization().getId())
                .employee(employee)
                .eventType(AttendanceEventType.CHECK_IN)
                .eventTime(now)
                .source(request.getSource())
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .deviceId(request.getDeviceId())
                .selfieMediaId(request.getSelfieMediaId())
                .recordedByUserId(recordedByUserId)
                .offlinePunchId(blankToNull(request.getOfflinePunchId()))
                .build();
        attendanceLogRepository.save(log);

        AttendanceStatus status = AttendanceStatus.PRESENT;
        HrEmployeeShift employeeShift = employeeShiftRepository
                .findByEmployeeIdAndShiftDate(employee.getId(), today)
                .orElse(null);
        // Auto-Shift Detection (Truein parity): if no shift rostered, match closest active org shift within +/- 3h
        if (employeeShift == null && shiftRepository != null) {
            employeeShift = autoAssignNearestShift(employee, today, now.toLocalTime());
        }
        if (employeeShift != null) {
            HrShift shift = employeeShift.getShift();
            LocalTime shiftStart = shift.getStartTime();
            int grace = shift.getGracePeriodMinutes() != null ? shift.getGracePeriodMinutes() : 0;
            int lateThresh = shift.getLateThresholdMinutes() != null ? shift.getLateThresholdMinutes() : 0;
            LocalTime lateCutoff = shiftStart.plusMinutes(grace).plusMinutes(lateThresh);
            if (now.toLocalTime().isAfter(lateCutoff) && lateThresh > 0) {
                status = AttendanceStatus.LATE;
            }
        }

        HrAttendance attendance = HrAttendance.builder()
                .organizationId(employee.getOrganization().getId())
                .employee(employee)
                .attendanceDate(today)
                .firstCheckIn(now.toLocalTime())
                .attendanceStatus(status)
                .build();
        attendance = attendanceRepository.save(attendance);

        // P1: create first session
        HrAttendanceSession session = HrAttendanceSession.builder()
                .attendance(attendance)
                .sessionIn(now)
                .build();
        attendanceSessionRepository.save(session);

        return toResponse(attendance);
    }

    @Transactional
    public AttendanceResponse checkOut(HrEmployee employee, CheckOutRequest request) {
        return checkOut(employee, request, null);
    }

    @Transactional
    public AttendanceResponse checkOut(HrEmployee employee, CheckOutRequest request, Long recordedByUserId) {
        requireSelfie(request.getSource(), request.getSelfieMediaId());
        verifyFieldSelfieIfEnabled(employee, request.getSource(), request.getSelfieBase64(), request.getLatitude(), request.getLongitude());
        requireOnGrounds(employee, request.getSource(), request.getLatitude(), request.getLongitude());
        LocalDateTime now = punchTime(request.getCapturedAt());
        Optional<AttendanceResponse> replay = alreadySynced(employee, request.getOfflinePunchId(), now.toLocalDate());
        if (replay.isPresent()) return replay.get();
        LocalDate today = now.toLocalDate();

        if (timeGuardEvaluator != null) {
            timeGuardEvaluator.evaluateEmployeePunch(
                    employee,
                    request.getDeviceId() != null ? request.getDeviceId() : request.getSource(),
                    request.getLatitude(),
                    request.getLongitude(),
                    now);
        }

        HrAttendance attendance = attendanceRepository.findByEmployeeIdAndAttendanceDate(employee.getId(), today)
                .orElseThrow(() -> new IllegalStateException("No check-in found for today. Please check in first."));
        if (attendance.getFirstCheckIn() != null && now.toLocalTime().isBefore(attendance.getFirstCheckIn())) {
            throw new IllegalStateException("This check-out is earlier than the day's check-in.");
        }

        HrAttendanceLog log = HrAttendanceLog.builder()
                .organizationId(employee.getOrganization().getId())
                .employee(employee)
                .eventType(AttendanceEventType.CHECK_OUT)
                .eventTime(now)
                .source(request.getSource())
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .deviceId(request.getDeviceId())
                .selfieMediaId(request.getSelfieMediaId())
                .recordedByUserId(recordedByUserId)
                .offlinePunchId(blankToNull(request.getOfflinePunchId()))
                .build();
        attendanceLogRepository.save(log);

        // P1: close the open session
        Optional<HrAttendanceSession> openSession = attendanceSessionRepository
                .findTopByAttendanceIdAndSessionOutIsNullOrderBySessionInDesc(attendance.getId());
        if (openSession.isPresent()) {
            HrAttendanceSession session = openSession.get();
            session.setSessionOut(now);
            attendanceSessionRepository.save(session);
        }

        // P1: night shift detection
        if (attendance.getFirstCheckIn() != null && now.toLocalDate().isAfter(attendance.getAttendanceDate())) {
            attendance.setIsNightShift(true);
        }

        attendance.setLastCheckOut(now.toLocalTime());

        // P1: recalculate total work minutes from all sessions
        int totalWorkMinutes = calculateWorkMinutesFromSessions(attendance.getId());
        attendance.setTotalWorkMinutes(totalWorkMinutes);

        // P1: overtime calculation vs standard shift
        int standardMinutes = getStandardShiftMinutes(employee.getOrganization().getId(), employee.getId(), today);
        attendance.setOvertimeMinutes(Math.max(0, totalWorkMinutes - standardMinutes));

        attendance = attendanceRepository.save(attendance);
        return toResponse(attendance);
    }

    // P1: start a break (closes current session, opens a new one on return)
    @Transactional
    public AttendanceResponse startBreak(HrEmployee employee) {
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();

        HrAttendance attendance = attendanceRepository.findByEmployeeIdAndAttendanceDate(employee.getId(), today)
                .orElseThrow(() -> new IllegalStateException("No check-in found for today"));

        // Close the open session at break start
        attendanceSessionRepository
                .findTopByAttendanceIdAndSessionOutIsNullOrderBySessionInDesc(attendance.getId())
                .ifPresent(session -> {
                    session.setSessionOut(now);
                    attendanceSessionRepository.save(session);
                });

        return toResponse(attendance);
    }

    // P1: end a break (opens a new session)
    @Transactional
    public AttendanceResponse endBreak(HrEmployee employee) {
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();

        HrAttendance attendance = attendanceRepository.findByEmployeeIdAndAttendanceDate(employee.getId(), today)
                .orElseThrow(() -> new IllegalStateException("No check-in found for today"));

        HrAttendanceSession newSession = HrAttendanceSession.builder()
                .attendance(attendance)
                .sessionIn(now)
                .build();
        attendanceSessionRepository.save(newSession);

        return toResponse(attendance);
    }

    private int calculateWorkMinutesFromSessions(Long attendanceId) {
        List<HrAttendanceSession> sessions = attendanceSessionRepository
                .findByAttendanceIdOrderBySessionInAsc(attendanceId);
        int total = 0;
        for (HrAttendanceSession s : sessions) {
            if (s.getSessionOut() != null) {
                total += (int) Duration.between(s.getSessionIn(), s.getSessionOut()).toMinutes();
            }
        }
        return total;
    }

    private int getStandardShiftMinutes(Long orgId, Long employeeId, LocalDate date) {
        return employeeShiftRepository.findByEmployeeIdAndShiftDate(employeeId, date)
                .map(es -> {
                    HrShift shift = es.getShift();
                    if (shift.getStartTime() != null && shift.getEndTime() != null) {
                        int minutes = (int) Duration.between(shift.getStartTime(), shift.getEndTime()).toMinutes();
                        // Handle overnight shifts
                        if (minutes < 0) minutes += 24 * 60;
                        int breakMins = shift.getBreakMinutes() != null ? shift.getBreakMinutes() : 0;
                        return Math.max(0, minutes - breakMins);
                    }
                    return 480;
                })
                .orElse(480);
    }

    @Transactional
    public AttendanceResponse correctAttendance(Long orgId, Long attendanceId,
                                                 AttendanceCorrectionRequest request, Long correctedBy) {
        HrAttendance attendance = attendanceRepository.findById(attendanceId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException("Attendance record not found"));

        if (!attendance.getOrganizationId().equals(orgId)) {
            throw new AccessDeniedException("Attendance record not in your organization");
        }

        correctionRepository.save(HrAttendanceCorrection.builder()
                .organizationId(orgId)
                .attendance(attendance)
                .originalCheckIn(attendance.getFirstCheckIn())
                .originalCheckOut(attendance.getLastCheckOut())
                .originalStatus(attendance.getAttendanceStatus().name())
                .correctedCheckIn(request.getCorrectedCheckIn())
                .correctedCheckOut(request.getCorrectedCheckOut())
                .correctedStatus(request.getCorrectedStatus())
                .reason(request.getReason())
                .correctedBy(correctedBy)
                .build());

        if (request.getCorrectedCheckIn() != null) attendance.setFirstCheckIn(request.getCorrectedCheckIn());
        if (request.getCorrectedCheckOut() != null) attendance.setLastCheckOut(request.getCorrectedCheckOut());
        if (request.getCorrectedStatus() != null) {
            attendance.setAttendanceStatus(AttendanceStatus.valueOf(request.getCorrectedStatus()));
        }
        if (attendance.getFirstCheckIn() != null && attendance.getLastCheckOut() != null) {
            int minutes = (int) Duration.between(attendance.getFirstCheckIn(), attendance.getLastCheckOut()).toMinutes();
            attendance.setTotalWorkMinutes(Math.max(0, minutes));
        }

        return toResponse(attendanceRepository.save(attendance));
    }

    @Transactional
    public AttendanceResponse approveOvertime(Long orgId, Long attendanceId, Long approvedBy) {
        HrAttendance attendance = attendanceRepository.findById(attendanceId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException("Attendance not found"));
        if (!attendance.getOrganizationId().equals(orgId)) {
            throw new AccessDeniedException("Attendance record not in your organization");
        }
        attendance.setOvertimeApproved(true);
        attendance.setOvertimeApprovedBy(approvedBy);
        return toResponse(attendanceRepository.save(attendance));
    }

    @Transactional(readOnly = true)
    public List<AttendanceResponse> getMyAttendance(Long employeeId, LocalDate from, LocalDate to) {
        return attendanceRepository.findByEmployeeIdAndAttendanceDateBetween(employeeId, from, to)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // P0: manager-authorised employee-specific attendance
    @Transactional(readOnly = true)
    public List<AttendanceResponse> getAttendanceByEmployee(Long orgId, Long employeeId, String month) {
        LocalDate from;
        LocalDate to;
        if (month != null && !month.isBlank()) {
            YearMonth ym = YearMonth.parse(month);
            from = ym.atDay(1);
            to = ym.atEndOfMonth();
        } else {
            to = LocalDate.now();
            from = to.minusDays(29);
        }
        return attendanceRepository.findByEmployeeIdAndAttendanceDateBetween(employeeId, from, to)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<AttendanceResponse> getAttendanceReport(Long orgId, LocalDate date, Pageable pageable) {
        return attendanceRepository.findByOrganizationIdAndAttendanceDate(orgId, date, pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public AttendanceSummaryResponse getDailySummary(Long orgId, LocalDate date) {
        long present = attendanceRepository.countByOrganizationIdAndAttendanceDateAndAttendanceStatus(orgId, date, AttendanceStatus.PRESENT);
        long late = attendanceRepository.countByOrganizationIdAndAttendanceDateAndAttendanceStatus(orgId, date, AttendanceStatus.LATE);
        long absent = attendanceRepository.countByOrganizationIdAndAttendanceDateAndAttendanceStatus(orgId, date, AttendanceStatus.ABSENT);
        long onLeave = attendanceRepository.countByOrganizationIdAndAttendanceDateAndAttendanceStatus(orgId, date, AttendanceStatus.ON_LEAVE);
        long halfDay = attendanceRepository.countByOrganizationIdAndAttendanceDateAndAttendanceStatus(orgId, date, AttendanceStatus.HALF_DAY);

        return AttendanceSummaryResponse.builder()
                .totalPresent(present + late)
                .totalAbsent(absent)
                .totalOnLeave(onLeave)
                .totalHalfDay(halfDay)
                .totalWorkingDays(present + late + absent + onLeave + halfDay)
                .build();
    }

    private AttendanceResponse toResponse(HrAttendance att) {
        return AttendanceResponse.builder()
                .date(att.getAttendanceDate())
                .firstCheckIn(att.getFirstCheckIn())
                .lastCheckOut(att.getLastCheckOut())
                .totalWorkMinutes(att.getTotalWorkMinutes())
                .status(att.getAttendanceStatus())
                .overtimeMinutes(att.getOvertimeMinutes())
                .overtimeApproved(att.getOvertimeApproved())
                .remarks(att.getRemarks())
                .build();
    }

    private void requireOnGrounds(HrEmployee employee, String source, Double latitude, Double longitude) {
        if (geofence != null && employee.getOrganization() != null) {
            geofence.require(employee.getOrganization().getCommunityId(), source, latitude, longitude);
        }
    }

    @Transactional(readOnly = true)
    public String exportAttendanceCsv(Long orgId, LocalDate from, LocalDate to, String formatType) {
        List<HrAttendance> records = attendanceRepository
                .findByOrganizationIdAndAttendanceDateBetweenOrderByAttendanceDateAsc(orgId, from, to);

        String fmt = formatType == null ? "MUSTER_ROLL_FORM_D" : formatType.trim().toUpperCase();
        StringBuilder sb = new StringBuilder();

        if ("KEKA".equals(fmt)) {
            sb.append("Employee Code,Employee Name,Attendance Date,First In,Last Out,Total Hours,Overtime Hours,Shift Name,Status\n");
            for (HrAttendance r : records) {
                HrEmployee e = r.getEmployee();
                String code = e != null && e.getEmployeeCode() != null ? e.getEmployeeCode() : String.valueOf(e != null ? e.getId() : "");
                String name = fullNameOf(e);
                String shiftName = shiftNameOf(e, r.getAttendanceDate());
                double hrs = (r.getTotalWorkMinutes() != null ? r.getTotalWorkMinutes() : 0) / 60.0;
                double otHrs = (r.getOvertimeMinutes() != null ? r.getOvertimeMinutes() : 0) / 60.0;
                sb.append(csvRow(code, name, r.getAttendanceDate(), timeStr(r.getFirstCheckIn()), timeStr(r.getLastCheckOut()),
                        String.format("%.2f", hrs), String.format("%.2f", otHrs), shiftName, statusStr(r))).append('\n');
            }
        } else if ("GREYTHR".equals(fmt)) {
            sb.append("Emp_No,Employee_Name,Swipe_Date,Swipe_Time,Direction,Door_Name\n");
            for (HrAttendance r : records) {
                HrEmployee e = r.getEmployee();
                String code = e != null && e.getEmployeeCode() != null ? e.getEmployeeCode() : String.valueOf(e != null ? e.getId() : "");
                String name = fullNameOf(e);
                if (r.getFirstCheckIn() != null) {
                    sb.append(csvRow(code, name, r.getAttendanceDate(), timeStr(r.getFirstCheckIn()), "IN", "Main Gate Turnstile")).append('\n');
                }
                if (r.getLastCheckOut() != null) {
                    sb.append(csvRow(code, name, r.getAttendanceDate(), timeStr(r.getLastCheckOut()), "OUT", "Main Gate Turnstile")).append('\n');
                }
            }
        } else if ("TALLY".equals(fmt)) {
            sb.append("EmpId,EmployeeName,AttendanceDate,PresentStatus,PayableHours,OvertimeMinutes,OvertimeApproved\n");
            for (HrAttendance r : records) {
                HrEmployee e = r.getEmployee();
                String code = e != null && e.getEmployeeCode() != null ? e.getEmployeeCode() : String.valueOf(e != null ? e.getId() : "");
                double hrs = (r.getTotalWorkMinutes() != null ? r.getTotalWorkMinutes() : 0) / 60.0;
                sb.append(csvRow(code, fullNameOf(e), r.getAttendanceDate(), statusStr(r),
                        String.format("%.2f", hrs), r.getOvertimeMinutes() != null ? r.getOvertimeMinutes() : 0,
                        Boolean.TRUE.equals(r.getOvertimeApproved()))).append('\n');
            }
        } else {
            // MUSTER_ROLL_FORM_D (Indian Labour Code / Factories / CLRA Form D register)
            sb.append("Sl No,Employee Code,Employee Name,Date,Shift,In Time,Out Time,Work Hours,Overtime Hours,Overtime Approved,Status\n");
            int idx = 1;
            for (HrAttendance r : records) {
                HrEmployee e = r.getEmployee();
                String code = e != null && e.getEmployeeCode() != null ? e.getEmployeeCode() : String.valueOf(e != null ? e.getId() : "");
                String shiftName = shiftNameOf(e, r.getAttendanceDate());
                double hrs = (r.getTotalWorkMinutes() != null ? r.getTotalWorkMinutes() : 0) / 60.0;
                double otHrs = (r.getOvertimeMinutes() != null ? r.getOvertimeMinutes() : 0) / 60.0;
                sb.append(csvRow(idx++, code, fullNameOf(e), r.getAttendanceDate(), shiftName,
                        timeStr(r.getFirstCheckIn()), timeStr(r.getLastCheckOut()),
                        String.format("%.2f", hrs), String.format("%.2f", otHrs),
                        Boolean.TRUE.equals(r.getOvertimeApproved()) ? "YES" : "NO",
                        statusStr(r))).append('\n');
            }
        }
        return sb.toString();
    }

    private HrEmployeeShift autoAssignNearestShift(HrEmployee employee, LocalDate today, LocalTime nowTime) {
        try {
            List<HrShift> activeShifts = shiftRepository.findByOrganizationIdAndIsActiveTrue(employee.getOrganization().getId());
            HrShift best = null;
            long bestDiffMins = Long.MAX_VALUE;
            for (HrShift s : activeShifts) {
                if (s.getStartTime() == null) continue;
                long diff = Math.abs(Duration.between(s.getStartTime(), nowTime).toMinutes());
                if (diff > 12 * 60) diff = 24 * 60 - diff;
                if (diff <= 180 && diff < bestDiffMins) {
                    bestDiffMins = diff;
                    best = s;
                }
            }
            if (best != null) {
                return employeeShiftRepository.save(HrEmployeeShift.builder()
                        .organizationId(employee.getOrganization().getId())
                        .employee(employee)
                        .shift(best)
                        .shiftDate(today)
                        .build());
            }
        } catch (Exception ignored) {
            // Non-fatal: fall back to standard shift duration
        }
        return null;
    }

    private String shiftNameOf(HrEmployee e, LocalDate date) {
        if (e == null) return "Unassigned";
        return employeeShiftRepository.findByEmployeeIdAndShiftDate(e.getId(), date)
                .map(es -> es.getShift() != null ? es.getShift().getShiftName() : "Unassigned")
                .orElse("Standard Shift");
    }

    private static String fullNameOf(HrEmployee e) {
        if (e == null) return "Staff Member";
        return (e.getFirstName() + " " + (e.getLastName() != null ? e.getLastName() : "")).trim();
    }

    private static String timeStr(LocalTime t) {
        return t == null ? "" : t.toString();
    }

    private static String statusStr(HrAttendance r) {
        return r.getAttendanceStatus() != null ? r.getAttendanceStatus().name() : "";
    }

    private static String csvRow(Object... cols) {
        StringBuilder row = new StringBuilder();
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) row.append(',');
            String raw = cols[i] == null ? "" : String.valueOf(cols[i]);
            String safe = raw.length() > 0 && "=+-@".indexOf(raw.charAt(0)) >= 0 ? "'" + raw : raw;
            row.append('"').append(safe.replace("\"", "\"\"")).append('"');
        }
        return row.toString();
    }

    private void verifyFieldSelfieIfEnabled(
            HrEmployee employee, String source, String selfieBase64, Double lat, Double lng) {
        if (!"SELFIE".equalsIgnoreCase(source) || trustedVerifier == null || !trustedVerifier.isConfigured()) {
            return;
        }
        if (biometricEnrollmentRepository == null || employee.getManaUserId() == null) {
            return;
        }
        var enrollOpt = biometricEnrollmentRepository.findByUserId(employee.getManaUserId())
                .filter(e -> e.getEnrollmentStatus() == com.manacommunity.api.access.biometric.BiometricEnums.EnrollmentStatus.ENROLLED
                        && e.getEmbeddingVectorB64() != null && !e.getEmbeddingVectorB64().isBlank());
        if (enrollOpt.isEmpty()) {
            return;
        }
        if (selfieBase64 == null || selfieBase64.isBlank()) {
            throw new IllegalStateException("Live selfie image payload is required for biometric verification");
        }
        try {
            List<Double> vec = new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                    enrollOpt.get().getEmbeddingVectorB64(),
                    new com.fasterxml.jackson.core.type.TypeReference<>() {});
            var candidate = new com.manacommunity.api.access.biometric.TrustedBiometricVerifier.EnrolledCandidate(
                    employee.getManaUserId(),
                    fullNameOf(employee),
                    "RESIDENT",
                    null,
                    vec
            );
            var match = trustedVerifier.matchFace(selfieBase64, "MOBILE_FIELD_SELFIE", List.of(candidate));
            if (timeGuardEvaluator != null && (!match.live() || match.spoofDetected() || !match.verified())) {
                Long orgId = employee.getOrganization() != null ? employee.getOrganization().getId() : 1L;
                Long commId = employee.getOrganization() != null && employee.getOrganization().getCommunityId() != null
                        ? employee.getOrganization().getCommunityId() : 1L;
                timeGuardEvaluator.evaluateBiometricAttempt(
                        orgId, commId, fullNameOf(employee),
                        com.manacommunity.api.access.biometric.BiometricEnums.BiometricPersonType.RESIDENT,
                        null, "MOBILE_FIELD_SELFIE", match.confidence(), match.livenessScore(),
                        match.live(), match.spoofDetected(), lat, lng);
            }
            if (!match.live() || match.spoofDetected() || !match.verified()) {
                throw new IllegalStateException(
                        match.message() != null && !match.message().isBlank()
                                ? "Biometric selfie check failed: " + match.message()
                                : "Biometric selfie verification failed");
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to verify selfie biometric right now");
        }
    }

    /** Offline punches may arrive late, but not from the future or after more than a day. */
    static final java.time.Duration OFFLINE_PUNCH_MAX_AGE = java.time.Duration.ofHours(24);

    static LocalDateTime punchTime(LocalDateTime capturedAt) {
        LocalDateTime now = LocalDateTime.now();
        if (capturedAt == null) return now;
        if (capturedAt.isAfter(now.plusMinutes(5))) {
            throw new IllegalStateException("The punch time is in the future. Check the phone's clock.");
        }
        if (capturedAt.isBefore(now.minus(OFFLINE_PUNCH_MAX_AGE))) {
            throw new IllegalStateException("This offline punch is more than a day old. Ask HR to correct your attendance.");
        }
        return capturedAt;
    }

    /** A punch synced again from the phone is answered with what was recorded the first time. */
    private Optional<AttendanceResponse> alreadySynced(HrEmployee employee, String offlinePunchId, LocalDate day) {
        if (offlinePunchId == null || offlinePunchId.isBlank()) return Optional.empty();
        return attendanceLogRepository.findByOfflinePunchId(offlinePunchId.trim())
                .map(log -> {
                    if (log.getEmployee() == null || !employee.getId().equals(log.getEmployee().getId())) {
                        throw new IllegalStateException("That offline punch id belongs to someone else.");
                    }
                    return attendanceRepository.findByEmployeeIdAndAttendanceDate(employee.getId(), log.getEventTime().toLocalDate())
                            .map(this::toResponse)
                            .orElseThrow(() -> new IllegalStateException("Already recorded."));
                });
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static void requireSelfie(String source, String selfieMediaId) {
        if ("SELFIE".equalsIgnoreCase(source) && (selfieMediaId == null || selfieMediaId.isBlank())) {
            throw new IllegalStateException("A selfie is required for this attendance punch");
        }
    }
}
