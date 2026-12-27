package com.manacommunity.api.rbac.temporary;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Roles held until a date. Administrators manage those of their own society. */
@RestController
@RequestMapping("/api/temporary-roles")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
@RequiredArgsConstructor
public class TemporaryRoleController {

    public record Give(Long personId, String role, LocalDate from, LocalDate until) {
    }

    public record NewEnd(LocalDate until) {
    }

    private final TemporaryRoleService temporaryRoles;
    private final LoggedInUserService signedIn;

    @GetMapping("/mine")
    @PreAuthorize("isAuthenticated()")
    public List<TemporaryRoleResponse> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return temporaryRoles.mine(signedIn.resolve(principal));
    }

    @GetMapping
    public List<TemporaryRoleResponse> inSociety(@AuthenticationPrincipal UserPrincipal principal) {
        return temporaryRoles.inSociety(signedIn.resolve(principal));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TemporaryRoleResponse give(@RequestBody Give wanted, @AuthenticationPrincipal UserPrincipal principal) {
        return temporaryRoles.give(signedIn.resolve(principal), wanted.personId(), wanted.role(), wanted.from(), wanted.until());
    }

    @PutMapping("/{id}")
    public TemporaryRoleResponse changeEnd(@PathVariable Long id, @RequestBody NewEnd end,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return temporaryRoles.changeEnd(signedIn.resolve(principal), id, end.until());
    }

    @PostMapping("/{id}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        temporaryRoles.end(signedIn.resolve(principal), id);
    }

    @PostMapping("/{id}/permanent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void makePermanent(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        temporaryRoles.makePermanent(signedIn.resolve(principal), id);
    }
}
