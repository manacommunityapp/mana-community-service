package com.manacommunity.api.childsecurity.controller;

import com.manacommunity.api.childsecurity.entity.ChildProfile;
import com.manacommunity.api.childsecurity.service.ChildGuardianService;
import com.manacommunity.api.childsecurity.service.ChildGuardianService.ChildView;
import com.manacommunity.api.childsecurity.service.ChildGuardianService.ExitView;
import com.manacommunity.api.childsecurity.service.ChildGuardianService.NewChild;
import com.manacommunity.api.childsecurity.service.ChildGuardianService.NewGuardian;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/child-security")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ChildGuardianController {

    private final ChildGuardianService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/guardian/children")
    public List<ChildView> myChildren(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return service.myChildren(communityOf(caller), caller);
    }

    @GetMapping("/guardian/exits")
    public List<ExitView> myExits(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return service.myExits(communityOf(caller), caller);
    }

    @PostMapping("/guardian/children")
    public ChildView register(@AuthenticationPrincipal UserPrincipal principal, @RequestBody NewChild child) {
        AppUser caller = loggedInUserService.resolve(principal);
        return service.register(communityOf(caller), caller, child);
    }

    @PostMapping("/guardian/children/{childId}/guardians")
    public ChildView addGuardian(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long childId,
                                 @RequestBody NewGuardian guardian) {
        AppUser caller = loggedInUserService.resolve(principal);
        return service.addGuardian(communityOf(caller), caller, childId, guardian);
    }

    @PostMapping("/children/{childId}/verify")
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public ChildProfile verify(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long childId) {
        return service.verify(communityOf(loggedInUserService.resolve(principal)), childId);
    }

    private static String communityOf(AppUser caller) {
        Long communityId = caller.getCommunity() != null ? caller.getCommunity().getId() : null;
        if (caller.hasRole("SUPER_ADMIN") && TenantContext.getCommunityId() != null) {
            communityId = TenantContext.getCommunityId();
        }
        if (communityId == null) {
            throw new AccessDeniedException("A community is required for child security.");
        }
        return String.valueOf(communityId);
    }
}
