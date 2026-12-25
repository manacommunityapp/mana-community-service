package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.hrm.service.SupervisorPunchService;
import com.manacommunity.api.hrm.service.SupervisorPunchService.PunchRequest;
import com.manacommunity.api.hrm.service.SupervisorPunchService.PunchResult;
import com.manacommunity.api.hrm.service.SupervisorPunchService.TeamMember;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Supervisor punch: check team members in or out from the supervisor's phone. Access is checked in the service. */
@RestController
@RequestMapping("/api/v1/hr/attendance/organizations/{orgId}/supervisor")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HrSupervisorPunchController {

    private final SupervisorPunchService supervisorPunch;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/team")
    public List<TeamMember> team(@PathVariable Long orgId, @AuthenticationPrincipal UserPrincipal principal) {
        return supervisorPunch.team(loggedInUserService.resolve(principal), orgId);
    }

    @PostMapping("/punch")
    public List<PunchResult> punch(@PathVariable Long orgId, @RequestBody PunchRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return supervisorPunch.punch(loggedInUserService.resolve(principal), orgId, request);
    }
}
