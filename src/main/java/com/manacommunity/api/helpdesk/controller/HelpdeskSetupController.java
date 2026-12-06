package com.manacommunity.api.helpdesk.controller;

import com.manacommunity.api.helpdesk.entity.HelpdeskCategory;
import com.manacommunity.api.helpdesk.service.HelpdeskSetupService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/helpdesk-setup")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HelpdeskSetupController {

    private static final String MANAGERS =
            "hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','HELPDESK_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER')";

    private final HelpdeskSetupService service;
    private final LoggedInUserService loggedInUserService;

    /** Active categories for anyone raising a ticket. */
    @GetMapping("/categories")
    public List<HelpdeskCategory> categories(@AuthenticationPrincipal UserPrincipal principal) {
        return service.categories(community(principal), false);
    }

    @GetMapping("/categories/all")
    @PreAuthorize(MANAGERS)
    public List<HelpdeskCategory> allCategories(@AuthenticationPrincipal UserPrincipal principal) {
        return service.categories(community(principal), true);
    }

    @PostMapping("/categories")
    @PreAuthorize(MANAGERS)
    public HelpdeskCategory create(@RequestBody HelpdeskSetupService.CategoryInput input,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return service.save(community(principal), null, input);
    }

    @PutMapping("/categories/{id}")
    @PreAuthorize(MANAGERS)
    public HelpdeskCategory update(@PathVariable Long id, @RequestBody HelpdeskSetupService.CategoryInput input,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return service.save(community(principal), id, input);
    }

    @GetMapping("/escalation")
    @PreAuthorize(MANAGERS)
    public List<HelpdeskSetupService.Level> ladder(@RequestParam(required = false) String category,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return service.ladder(community(principal), category);
    }

    @PutMapping("/escalation")
    @PreAuthorize(MANAGERS)
    public List<HelpdeskSetupService.Level> saveLadder(@RequestParam(required = false) String category,
                                                       @RequestBody List<HelpdeskSetupService.Level> levels,
                                                       @AuthenticationPrincipal UserPrincipal principal) {
        return service.saveLadder(community(principal), category, levels);
    }

    @GetMapping("/closure-report")
    @PreAuthorize(MANAGERS)
    public List<HelpdeskSetupService.ClosureRow> closureReport(
            @RequestParam(required = false) String groupBy,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return service.closureReport(community(principal), groupBy, from, to);
    }

    private Long community(UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null) {
            throw new AccessDeniedException("You are not linked to a community.");
        }
        return user.getCommunity().getId();
    }
}
