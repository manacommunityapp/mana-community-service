package com.manacommunity.api.staff.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.staff.entity.StaffAccessRule;
import com.manacommunity.api.staff.repository.StaffAccessRuleRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StaffAccessRuleService {

    private final StaffAccessRuleRepository repo;
    private final StaffAccess access;

    @Transactional
    public StaffAccessRule setRule(UserPrincipal caller, Long staffId, DayOfWeek day, LocalTime from, LocalTime until) {
        Long communityId = access.communityOf(staffId, caller);
        access.requireMayManageRules(caller);
        if (!from.isBefore(until)) {
            // isAccessAllowed compares within one day, so such a window would let nobody in.
            throw new InvalidInputException("allowedFrom must be earlier than allowedUntil");
        }
        StaffAccessRule rule = repo.findByStaffIdAndDayOfWeek(staffId, day.name())
                .orElseGet(() -> StaffAccessRule.builder().staffId(staffId).dayOfWeek(day.name()).build());
        rule.setCommunityId(communityId); // also takes back a rule another society once set
        rule.setAllowedFrom(from);
        rule.setAllowedUntil(until);
        rule.setIsActive(true);
        return repo.save(rule);
    }

    /** Every rule the gate applies to this staff member, whichever society set it. */
    @Transactional(readOnly = true)
    public List<StaffAccessRule> getRules(Long staffId, UserPrincipal caller) {
        access.communityOf(staffId, caller);
        return repo.findByStaffIdAndIsActiveTrueOrderByDayOfWeek(staffId);
    }

    @Transactional
    public void deleteRule(Long id, UserPrincipal caller) {
        StaffAccessRule rule = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rule not found"));
        access.communityOf(rule.getStaffId(), caller);
        access.requireMayManageRules(caller);
        rule.setIsActive(false);
        repo.save(rule);
    }

    @Transactional(readOnly = true)
    public boolean isAccessAllowed(Long staffId, String dayOfWeek, LocalTime currentTime) {
        return repo.findByStaffIdAndDayOfWeek(staffId, dayOfWeek)
                .map(r -> r.getIsActive()
                        && !currentTime.isBefore(r.getAllowedFrom())
                        && !currentTime.isAfter(r.getAllowedUntil()))
                .orElse(true); // no rule = always allowed
    }
}
