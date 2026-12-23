package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Access to each module is decided in {@link AnalyticsHubService}. */
@RestController
@RequestMapping("/api/analytics/hub")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class AnalyticsHubController {

    private final AnalyticsHubService service;

    @GetMapping
    public ApiResponse<List<AnalyticsModule>> modules(@AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.ok(service.modulesFor(principal));
    }

    @GetMapping("/{module}/{page}")
    public ApiResponse<AnalyticsReport> report(
            @PathVariable String module,
            @PathVariable String page,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.ok(service.report(principal, module, page, from, to));
    }
}
