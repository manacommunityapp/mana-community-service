package com.manacommunity.api.staff.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.staff.entity.StaffLeave;
import com.manacommunity.api.staff.repository.StaffLeaveRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StaffLeaveService {

    private static final String APPROVED = "APPROVED", CANCELLED = "CANCELLED";

    private final StaffLeaveRepository repo;
    private final StaffAccess access;
    private final LoggedInUserService loggedInUserService;

    @Transactional
    public StaffLeave markLeave(UserPrincipal caller, Long staffId, LocalDate date, String reason) {
        Long communityId = access.communityOf(staffId, caller);
        // The table holds one record per staff member and day, so a cancelled one is used again.
        StaffLeave leave = repo.findByStaffIdAndLeaveDate(staffId, date)
                .orElseGet(() -> StaffLeave.builder().communityId(communityId).staffId(staffId)
                        .leaveDate(date).status(CANCELLED).build());
        if (!communityId.equals(leave.getCommunityId()) || !CANCELLED.equals(leave.getStatus())) {
            throw new IllegalStateException("Leave is already recorded for this staff member on " + date);
        }
        leave.setResidentUserId(caller.getId());
        leave.setReason(reason);
        leave.setStatus(APPROVED);
        return repo.save(leave);
    }

    /** Leave in the given month, or in the current month up to today. */
    @Transactional(readOnly = true)
    public List<StaffLeave> getLeaves(UserPrincipal caller, Long staffId, YearMonth month) {
        Long communityId = access.communityOf(staffId, caller);
        LocalDate today = LocalDate.now();
        LocalDate from = month != null ? month.atDay(1) : today.withDayOfMonth(1);
        LocalDate to = month != null ? month.atEndOfMonth() : today;
        return repo.findByStaffIdAndCommunityIdAndLeaveDateBetweenOrderByLeaveDate(staffId, communityId, from, to);
    }

    @Transactional
    public void cancelLeave(UserPrincipal principal, Long id) {
        AppUser caller = loggedInUserService.resolve(principal);
        StaffLeave leave = repo.findById(id)
                .filter(l -> AccessRules.inSociety(caller, l.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("Leave not found"));
        if (!principal.getId().equals(leave.getResidentUserId())
                && !AccessRules.isOffice(caller) && !AccessRules.isPlatformAdmin(caller)) {
            throw new AccessDeniedException("Only the person who marked this leave or a manager may cancel it.");
        }
        leave.setStatus(CANCELLED);
        repo.save(leave);
    }
}
