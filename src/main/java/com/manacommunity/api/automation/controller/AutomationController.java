package com.manacommunity.api.automation.controller;

import com.manacommunity.api.automation.rules.SocietyRulesService;
import com.manacommunity.api.automation.rules.SocietyRulesService.Rule;
import com.manacommunity.api.automation.rules.SocietyRulesService.RuleUpdate;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The society's built-in rules (Automation screen). There is no free-form rule builder: each rule is a
 * real job on the server that the society admin can switch on or off and tune.
 */
@RestController
@RequestMapping("/api/automation")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class AutomationController {

    private final SocietyRulesService rules;
    private final LoggedInUserService users;

    @GetMapping("/rules")
    public List<Rule> rules(@AuthenticationPrincipal UserPrincipal principal) {
        return rules.rules(principal.getCommunityId());
    }

    @PutMapping("/rules/{id}")
    public List<Rule> update(@PathVariable String id, @RequestBody RuleUpdate body, @AuthenticationPrincipal UserPrincipal principal) {
        return rules.update(users.resolve(principal), principal.getCommunityId(), id, body);
    }
}
