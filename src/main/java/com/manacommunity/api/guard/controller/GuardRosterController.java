package com.manacommunity.api.guard.controller;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.guard.dto.GuardShiftRequest;
import com.manacommunity.api.guard.dto.GuardShiftResponse;
import com.manacommunity.api.guard.entity.GuardShift;
import com.manacommunity.api.guard.repository.GuardShiftRepository;
import com.manacommunity.api.guard.service.GuardService;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Month view of guard duty, as the web roster screen presents it, on the existing shift records. */
@RestController
@RequestMapping("/api/guard/roster")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class GuardRosterController {

    private final GuardService guardService;
    private final GuardShiftRepository shifts;
    private final LoggedInUserService loggedInUserService;

    public record RosterRequest(Long guardId, LocalDate date, String shiftType, LocalTime startTime,
                                LocalTime endTime, String status) {
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(@RequestParam int month, @RequestParam int year,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = CommunityStaff.communityOf(staff(principal));
        YearMonth period = YearMonth.of(year, month);
        return guardService.getShiftsByRange(communityId, period.atDay(1), period.atEndOfMonth())
                .stream().map(shift -> view(communityId, shift)).toList();
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Map<String, Object>> create(@RequestBody RosterRequest request,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = staff(principal);
        if (request.guardId() == null || request.date() == null || request.startTime() == null || request.endTime() == null) {
            throw new InvalidInputException("Guard, date, start time and end time are required.");
        }
        GuardShiftResponse created = guardService.createShift(user, new GuardShiftRequest(
                request.guardId(), request.date(), request.startTime(), request.endTime(), null, null));
        return ResponseEntity.status(HttpStatus.CREATED).body(view(CommunityStaff.communityOf(user), created));
    }

    @PutMapping("/{id}")
    @Transactional
    public Map<String, Object> update(@PathVariable Long id, @RequestBody RosterRequest request,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = CommunityStaff.communityOf(staff(principal));
        GuardShift shift = shifts.findById(id)
                .filter(s -> s.getCommunity() != null && communityId.equals(s.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("GuardShift", id));
        if (request.date() != null) shift.setShiftDate(request.date());
        if (request.startTime() != null) shift.setStartTime(request.startTime());
        if (request.endTime() != null) shift.setEndTime(request.endTime());
        if (request.status() != null) shift.setStatus(toShiftStatus(request.status()));
        shifts.save(shift);
        return guardService.getShiftsByRange(communityId, shift.getShiftDate(), shift.getShiftDate()).stream()
                .filter(s -> s.id().equals(id))
                .findFirst()
                .map(s -> view(communityId, s))
                .orElseThrow(() -> new ResourceNotFoundException("GuardShift", id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        guardService.deleteShift(CommunityStaff.communityOf(staff(principal)), id);
        return ResponseEntity.noContent().build();
    }

    private AppUser staff(UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        CommunityStaff.require(user);
        return user;
    }

    private static GuardShift.ShiftStatus toShiftStatus(String status) {
        String value = status.trim().toUpperCase();
        if ("ABSENT".equals(value)) {
            return GuardShift.ShiftStatus.MISSED;
        }
        try {
            return GuardShift.ShiftStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("Unknown shift status: " + status);
        }
    }

    static String shiftType(LocalTime start) {
        if (start == null) {
            return "MORNING";
        }
        int hour = start.getHour();
        return hour >= 5 && hour < 13 ? "MORNING" : hour >= 13 && hour < 21 ? "EVENING" : "NIGHT";
    }

    private static Map<String, Object> view(Long communityId, GuardShiftResponse s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id());
        m.put("communityId", communityId);
        m.put("guardId", s.guardId());
        m.put("guardName", s.guardName());
        m.put("date", s.shiftDate());
        m.put("shiftType", shiftType(s.startTime()));
        m.put("startTime", s.startTime());
        m.put("endTime", s.endTime());
        m.put("status", "MISSED".equals(String.valueOf(s.status())) ? "ABSENT" : s.status());
        m.put("createdAt", null);
        return m;
    }
}
