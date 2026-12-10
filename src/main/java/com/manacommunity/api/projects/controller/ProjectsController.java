package com.manacommunity.api.projects.controller;

import com.manacommunity.api.projects.service.CommunityProjectService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** A society's own projects. The society is always the caller's, never one named in the request. */
@RestController
@RequestMapping("/api/projects")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ProjectsController {

    private final CommunityProjectService service;
    private final LoggedInUserService loggedInUserService;

    public record Progress(Integer progressPercent) {
    }

    @GetMapping
    public List<CommunityProjectService.Project> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(user(principal));
    }

    @GetMapping("/metrics")
    public CommunityProjectService.Metrics metrics(@AuthenticationPrincipal UserPrincipal principal) {
        return service.metrics(user(principal));
    }

    @GetMapping("/{id}")
    public CommunityProjectService.Project get(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.get(user(principal), id);
    }

    @PostMapping({"", "/from-resolution"})
    public CommunityProjectService.Project create(@RequestBody CommunityProjectService.NewProject project,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        return service.create(user(principal), project);
    }

    @PostMapping("/{id}/advance")
    public CommunityProjectService.Project advance(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.advance(user(principal), id);
    }

    @PostMapping("/{id}/milestones")
    public CommunityProjectService.Project addMilestone(@PathVariable Long id,
                                                        @RequestBody CommunityProjectService.NewMilestone milestone,
                                                        @AuthenticationPrincipal UserPrincipal principal) {
        return service.addMilestone(user(principal), id, milestone);
    }

    @PostMapping("/{id}/milestones/{milestoneId}/progress")
    public CommunityProjectService.Project progress(@PathVariable Long id, @PathVariable Long milestoneId,
                                                    @RequestBody Progress progress,
                                                    @AuthenticationPrincipal UserPrincipal principal) {
        return service.setProgress(user(principal), id, milestoneId, progress.progressPercent());
    }

    @PostMapping("/{id}/expenses")
    public CommunityProjectService.Project addExpense(@PathVariable Long id,
                                                      @RequestBody CommunityProjectService.NewExpense expense,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        return service.addExpense(user(principal), id, expense);
    }

    private AppUser user(UserPrincipal principal) {
        return loggedInUserService.resolve(principal);
    }
}
