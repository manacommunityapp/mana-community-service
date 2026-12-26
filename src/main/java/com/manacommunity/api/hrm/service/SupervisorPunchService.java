package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.dto.CheckInRequest;
import com.manacommunity.api.hrm.dto.CheckOutRequest;
import com.manacommunity.api.hrm.entity.HrAttendance;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrAttendanceRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Supervisor punch (Truein parity): a supervisor on site checks their crew in or out from their own phone,
 * for workers without a phone or when theirs fails. Who may: the organisation's HR admins and HR managers
 * (anyone in it), and managers (their direct reports). Each punch goes through the normal check-in so shift,
 * late marking, geofence and TimeGuard rules apply, is recorded with the supervisor's id and location, and
 * the worker is told it was made for them.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupervisorPunchService {

    public enum Direction { IN, OUT }

    public record TeamMember(Long employeeId, String name, String employeeCode, String designation,
                             String status, LocalTime firstCheckIn, LocalTime lastCheckOut) {
    }

    public record PunchRequest(List<Long> employeeIds, Direction direction, Double latitude, Double longitude,
                               String deviceId) {
    }

    public record PunchResult(Long employeeId, String name, boolean ok, String message) {
    }

    static final String SOURCE = "SUPERVISOR";
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("h:mm a");

    private final HrEmployeeRepository employees;
    private final HrEmployeeRoleRepository roles;
    private final HrAttendanceRepository attendance;
    private final HrAttendanceService attendanceService;

    @Autowired(required = false)
    private ExpoPushService push;

    /** The people the caller may punch for, with today's status. */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<TeamMember> team(AppUser user, Long orgId) {
        LocalDate today = LocalDate.now();
        return crew(user, orgId).values().stream()
                .sorted(Comparator.comparing(SupervisorPunchService::nameOf, String.CASE_INSENSITIVE_ORDER))
                .map(e -> {
                    HrAttendance a = attendance.findByEmployeeIdAndAttendanceDate(e.getId(), today).orElse(null);
                    String status = a == null || a.getFirstCheckIn() == null ? "NOT_IN"
                            : a.getLastCheckOut() == null ? "IN" : "OUT";
                    return new TeamMember(e.getId(), nameOf(e), e.getEmployeeCode(),
                            e.getDesignation() != null ? e.getDesignation().getDesignationName() : null,
                            status, a == null ? null : a.getFirstCheckIn(), a == null ? null : a.getLastCheckOut());
                })
                .toList();
    }

    /** Checks each chosen worker in or out. One worker's problem (already in, not in yet) does not stop the rest. */
    public List<PunchResult> punch(AppUser user, Long orgId, PunchRequest request) {
        if (request == null || request.direction() == null || request.employeeIds() == null || request.employeeIds().isEmpty()) {
            throw new InvalidInputException("Choose the workers and whether they are coming in or going out.");
        }
        if (request.latitude() == null || request.longitude() == null) {
            throw new InvalidInputException("Turn on location: a supervisor punch records where you are.");
        }
        Map<Long, HrEmployee> crew = crew(user, orgId);
        String supervisor = Optional.ofNullable(user.getFullName()).filter(n -> !n.isBlank()).orElse("Your supervisor");
        List<PunchResult> results = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(request.employeeIds())) {
            HrEmployee e = crew.get(id);
            if (e == null) {
                results.add(new PunchResult(id, null, false, "Not in your team."));
                continue;
            }
            try {
                if (request.direction() == Direction.IN) {
                    CheckInRequest in = new CheckInRequest();
                    in.setSource(SOURCE);
                    in.setLatitude(request.latitude());
                    in.setLongitude(request.longitude());
                    in.setDeviceId(request.deviceId());
                    attendanceService.checkInFor(orgId, id, in, user.getId());
                } else {
                    CheckOutRequest out = new CheckOutRequest();
                    out.setSource(SOURCE);
                    out.setLatitude(request.latitude());
                    out.setLongitude(request.longitude());
                    out.setDeviceId(request.deviceId());
                    attendanceService.checkOutFor(orgId, id, out, user.getId());
                }
                results.add(new PunchResult(id, nameOf(e), true,
                        request.direction() == Direction.IN ? "Checked in" : "Checked out"));
                tell(e, supervisor, request.direction());
            } catch (RuntimeException ex) {
                results.add(new PunchResult(id, nameOf(e), false,
                        ex.getMessage() != null ? ex.getMessage() : "Could not record the punch."));
            }
        }
        log.info("Supervisor punch {} by user {} in org {}: {} of {} recorded", request.direction(), user.getId(), orgId,
                results.stream().filter(PunchResult::ok).count(), results.size());
        return results;
    }

    /** Active employees the caller may punch for, by id. Never the caller themselves. */
    private Map<Long, HrEmployee> crew(AppUser user, Long orgId) {
        HrEmployee me = employees.findByOrganizationIdAndManaUserId(orgId, user.getId())
                .filter(e -> e.getEmploymentStatus().isWorking())
                .orElseThrow(() -> new AccessDeniedException("You are not part of this organisation."));
        Set<HrmRole> mine = EnumSet.noneOf(HrmRole.class);
        for (HrEmployeeRole r : roles.findByOrganizationIdAndEmployeeIdAndIsActiveTrue(orgId, me.getId())) {
            if (r.getRole() != null) mine.add(r.getRole());
        }
        List<HrEmployee> list;
        if (mine.contains(HrmRole.HR_ADMIN) || mine.contains(HrmRole.HR_MANAGER)) {
            list = employees.findByOrganizationIdAndEmploymentStatusIn(orgId,
                    List.of(EmploymentStatus.ACTIVE, EmploymentStatus.ON_NOTICE));
        } else if (mine.contains(HrmRole.MANAGER)) {
            list = employees.findDirectReports(me.getId()).stream()
                    .filter(e -> e.getOrganization() != null && orgId.equals(e.getOrganization().getId()))
                    .toList();
        } else {
            throw new AccessDeniedException("Only managers and HR can check in their team.");
        }
        Map<Long, HrEmployee> crew = new LinkedHashMap<>();
        for (HrEmployee e : list) {
            if (!e.getId().equals(me.getId())) crew.put(e.getId(), e);
        }
        return crew;
    }

    private void tell(HrEmployee e, String supervisor, Direction direction) {
        if (push == null || e.getManaUserId() == null) return;
        try {
            String what = direction == Direction.IN ? "checked you in" : "checked you out";
            push.sendToUser(e.getManaUserId(), "Attendance recorded for you",
                    supervisor + " " + what + " at " + LocalDateTime.now().format(HHMM)
                            + ". If that's wrong, ask HR to correct it.",
                    Map.of("type", "HR_SUPERVISOR_PUNCH", "url", "/hrm/attendance"), "default");
        } catch (Exception ex) {
            log.debug("Supervisor punch notice not sent to employee {}: {}", e.getId(), ex.getMessage());
        }
    }

    private static String nameOf(HrEmployee e) {
        return ((e.getFirstName() == null ? "" : e.getFirstName()) + " "
                + (e.getLastName() == null ? "" : e.getLastName())).trim();
    }
}
