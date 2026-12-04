package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.homeservice.dto.HomeServiceReportRequest;
import com.manacommunity.api.homeservice.model.entity.HomeServiceReportEntity;
import com.manacommunity.api.homeservice.service.HomeServiceReportService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController("homeServiceReportController")
@RequestMapping("/api/v1/home-services/reports")
@RequiredArgsConstructor
public class HomeServiceReportController {
    private final HomeServiceReportService reportService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HomeServiceReportEntity> createReport(@RequestBody HomeServiceReportRequest req,
                                                                 @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return ResponseEntity.ok(reportService.createReport(req, loggedInUserService.resolve(principal)));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<List<HomeServiceReportEntity>> getReports(@AuthenticationPrincipal UserPrincipal principal) {
        String communityId = String.valueOf(principal.getCommunityId());
        return ResponseEntity.ok(reportService.getCommunityReports(communityId));
    }
}
