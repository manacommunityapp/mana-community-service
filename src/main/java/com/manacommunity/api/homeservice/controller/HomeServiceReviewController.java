package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.homeservice.dto.HomeServiceReviewRequest;
import com.manacommunity.api.homeservice.model.entity.HomeServiceReviewEntity;
import com.manacommunity.api.homeservice.service.HomeServiceReviewService;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController("homeServiceReviewController")
@RequestMapping("/api/v1/home-services/reviews")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HomeServiceReviewController {
    private final HomeServiceReviewService reviewService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<HomeServiceReviewEntity> submitReview(@RequestBody HomeServiceReviewRequest req,
                                                                 @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return ResponseEntity.ok(reviewService.submitReview(req, loggedInUserService.resolve(principal)));
    }

    @GetMapping("/worker/{workerId}")
    public ResponseEntity<List<HomeServiceReviewEntity>> getReviews(@PathVariable String workerId,
                                                                     @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return ResponseEntity.ok(reviewService.getReviewsForWorker(workerId, String.valueOf(TenantContext.requireCommunityId())));
    }
}
