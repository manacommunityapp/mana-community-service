package com.manacommunity.api.homeservices.controller;

import com.manacommunity.api.homeservices.entity.HsRecurringPlan;
import com.manacommunity.api.homeservices.service.HsRecurringPlanService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * A resident's recurring home service plans, from the older home services
 * tables ({@code hs_recurring_plan}). Only what the Community app's Recurring
 * Plans screen uses is kept: the list, pause and cancel, each limited to the
 * plan's owner or the office. The rest of the older home services API
 * (bookings, packages, quality, payouts, ratings, workers, plan creation and
 * the morning delivery routes) was removed: no app used it and it had no
 * community checks. Home services now run on the newer {@code /api/v1/home-services} API.
 */
@RestController
@RequestMapping("/api/home-services/plans")
@RequiredArgsConstructor
public class HsRecurringPlanController {

    private final HsRecurringPlanService planService;

    @GetMapping("/my")
    public ResponseEntity<List<HsRecurringPlan>> myPlans(@AuthenticationPrincipal UserPrincipal p) {
        return ResponseEntity.ok(planService.myPlans(p.getUserId()));
    }

    @PutMapping("/{id}/pause")
    public ResponseEntity<HsRecurringPlan> pause(@PathVariable Long id) {
        return ResponseEntity.ok(planService.pause(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<HsRecurringPlan> cancel(@PathVariable Long id) {
        return ResponseEntity.ok(planService.cancel(id));
    }
}
