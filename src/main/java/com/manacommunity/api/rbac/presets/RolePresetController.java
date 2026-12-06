package com.manacommunity.api.rbac.presets;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Switches on the ready-made roles for the caller's society. */
@RestController
@RequestMapping("/api/roles/presets")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
@RequiredArgsConstructor
public class RolePresetController {

    private final RolePresetService presets;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = communityOf(principal);
        return presets.list().stream().map(p -> Map.<String, Object>of(
                "name", p.name(),
                "description", p.description(),
                "permissionCount", presets.permissionsFor(p.name(), communityId).size())).toList();
    }

    @PostMapping("/{name}/install")
    public RolePresetService.Installed install(@PathVariable String name, @AuthenticationPrincipal UserPrincipal principal) {
        return presets.install(name, communityOf(principal));
    }

    private Long communityOf(UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.hasRole("SUPER_ADMIN")) {
            return null;
        }
        return user.getCommunity() != null ? user.getCommunity().getId() : null;
    }
}
