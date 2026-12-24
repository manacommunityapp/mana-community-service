package com.manacommunity.api.staff.controller;

import com.manacommunity.api.staff.entity.StaffAccessRule;
import com.manacommunity.api.staff.service.StaffAccessRuleService;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

@RestController
@RequestMapping("/api/staff/access-rules")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class StaffAccessRuleController {

    private final StaffAccessRuleService staffAccessRuleService;

    @GetMapping("/{staffId}")
    public ResponseEntity<List<StaffAccessRule>> getRules(@PathVariable Long staffId,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(staffAccessRuleService.getRules(staffId, principal));
    }

    @PostMapping
    public ResponseEntity<StaffAccessRule> setRule(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AccessRuleRequest request) {
        StaffAccessRule rule = staffAccessRuleService.setRule(principal, request.staffId(),
                request.dayOfWeek(), request.allowedFrom(), request.allowedUntil());
        return ResponseEntity.status(HttpStatus.CREATED).body(rule);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteRule(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        staffAccessRuleService.deleteRule(id, principal);
        return ResponseEntity.noContent().build();
    }

    public record AccessRuleRequest(@NotNull Long staffId, @NotNull DayOfWeek dayOfWeek,
                                    @NotNull LocalTime allowedFrom, @NotNull LocalTime allowedUntil) {
    }
}
