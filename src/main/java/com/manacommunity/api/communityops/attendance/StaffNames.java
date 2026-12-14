package com.manacommunity.api.communityops.attendance;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Puts names on attendance records, which only store the staff member's user id. */
@Component
@RequiredArgsConstructor
public class StaffNames {

    private final AppUserRepository userRepository;

    public List<StaffShiftView> shifts(List<StaffShift> shifts) {
        Map<Long, AppUser> users = byId(shifts.stream().map(StaffShift::getStaffUserId).toList());
        return shifts.stream()
                .map(s -> StaffShiftView.of(s, nameOf(users.get(s.getStaffUserId()), s.getStaffUserId()),
                        roleOf(users.get(s.getStaffUserId()))))
                .toList();
    }

    public List<StaffLeaveView> leaves(List<StaffLeaveRequest> requests) {
        Map<Long, AppUser> users = byId(requests.stream().map(StaffLeaveRequest::getStaffUserId).toList());
        return requests.stream()
                .map(r -> StaffLeaveView.of(r, nameOf(users.get(r.getStaffUserId()), r.getStaffUserId())))
                .toList();
    }

    private Map<Long, AppUser> byId(List<Long> ids) {
        return userRepository.findAllById(ids.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
    }

    private static String nameOf(AppUser user, Long id) {
        return user != null && user.getFullName() != null ? user.getFullName() : "Staff #" + id;
    }

    private static String roleOf(AppUser user) {
        return user != null && user.getRole() != null ? user.getRole() : "";
    }
}
