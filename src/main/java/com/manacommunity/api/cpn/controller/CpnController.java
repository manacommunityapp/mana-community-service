package com.manacommunity.api.cpn.controller;

import com.manacommunity.api.cpn.entity.CpnJobReferral;
import com.manacommunity.api.cpn.entity.CpnMemberProfile;
import com.manacommunity.api.cpn.entity.CpnMentorshipBooking;
import com.manacommunity.api.cpn.service.CpnService;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Community Professional & Resident-Alumni Network — directory, alumni discovery,
 * job referrals, mentorship bookings, and network insights.
 */
@RestController
@RequestMapping("/api/cpn")
@RequiredArgsConstructor
public class CpnController {

    private final CpnService cpnService;
    private final LoggedInUserService loggedInUserService;
    private final com.manacommunity.api.cpn.service.CpnFeedService feedService;

    // ── Feed (posts and likes within the society) ──

    @GetMapping("/feed")
    public ResponseEntity<ApiResponse<List<com.manacommunity.api.cpn.service.CpnFeedService.PostView>>> feed(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ApiResponse.ok(feedService.feed(user, principal.getCommunityId())));
    }

    @PostMapping("/feed")
    public ResponseEntity<ApiResponse<com.manacommunity.api.cpn.service.CpnFeedService.PostView>> post(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody com.manacommunity.api.cpn.service.CpnFeedService.CreateRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                .body(ApiResponse.ok(feedService.create(user, principal.getCommunityId(), request)));
    }

    @PostMapping("/feed/{postId}/like")
    public ResponseEntity<ApiResponse<java.util.Map<String, Boolean>>> like(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long postId) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ApiResponse.ok(java.util.Map.of("liked", feedService.toggleLike(user, principal.getCommunityId(), postId))));
    }

    @DeleteMapping("/feed/{postId}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long postId) {
        feedService.delete(loggedInUserService.resolve(principal), principal.getCommunityId(), postId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/directory")
    public ResponseEntity<ApiResponse<List<CpnMemberProfile>>> getDirectory(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) Boolean alumniOnly) {
        return ResponseEntity.ok(ApiResponse.ok(
                cpnService.getDirectory(principal.getCommunityId(), communityId, domain, alumniOnly)));
    }

    @GetMapping("/profile/me")
    public ResponseEntity<ApiResponse<CpnMemberProfile>> getMyProfile(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ApiResponse.ok(cpnService.getMyProfile(user, principal.getCommunityId())));
    }

    @PutMapping("/profile/me")
    public ResponseEntity<ApiResponse<CpnMemberProfile>> upsertMyProfile(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CpnService.UpsertProfileRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        CpnMemberProfile saved = cpnService.upsertMyProfile(user, principal.getCommunityId(), request);
        return ResponseEntity.ok(ApiResponse.ok(saved, "CPN profile saved"));
    }

    @GetMapping("/jobs")
    public ResponseEntity<ApiResponse<List<CpnJobReferral>>> getJobs(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String domain) {
        return ResponseEntity.ok(ApiResponse.ok(
                cpnService.getJobs(principal.getCommunityId(), communityId, domain)));
    }

    @PostMapping("/jobs")
    public ResponseEntity<ApiResponse<CpnJobReferral>> createJob(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CpnService.CreateJobRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        CpnJobReferral created = cpnService.createJob(user, principal.getCommunityId(), request);
        return ResponseEntity.ok(ApiResponse.ok(created, "Job referral posted"));
    }

    @PostMapping("/jobs/{jobId}/referral")
    public ResponseEntity<ApiResponse<CpnJobReferral>> referJob(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long jobId) {
        CpnJobReferral updated = cpnService.referJob(principal.getCommunityId(), jobId);
        return ResponseEntity.ok(ApiResponse.ok(updated, "Referral recorded"));
    }

    @GetMapping("/mentors")
    public ResponseEntity<ApiResponse<List<CpnMemberProfile>>> getMentors(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String domain) {
        return ResponseEntity.ok(ApiResponse.ok(
                cpnService.getMentors(principal.getCommunityId(), communityId, domain)));
    }

    @PostMapping("/mentors/{mentorId}/book")
    public ResponseEntity<ApiResponse<CpnMentorshipBooking>> bookMentor(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long mentorId,
            @RequestBody CpnService.BookMentorRequest body) {
        AppUser user = loggedInUserService.resolve(principal);
        CpnMentorshipBooking booking = cpnService.bookMentor(user, principal.getCommunityId(), mentorId, body);
        return ResponseEntity.ok(ApiResponse.ok(booking, "Mentorship request sent"));
    }

    @GetMapping("/mentorships/my")
    public ResponseEntity<ApiResponse<List<CpnMentorshipBooking>>> getMyMentorships(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ApiResponse.ok(cpnService.getMyMentorships(user.getId())));
    }

    @PutMapping("/mentorships/{bookingId}/status")
    public ResponseEntity<ApiResponse<CpnMentorshipBooking>> updateMentorshipStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long bookingId,
            @RequestBody Map<String, String> body) {
        AppUser user = loggedInUserService.resolve(principal);
        CpnMentorshipBooking updated = cpnService.updateMentorshipStatus(
                user.getId(), bookingId, body.get("status"));
        return ResponseEntity.ok(ApiResponse.ok(updated, "Mentorship booking updated"));
    }

    @GetMapping("/ai-coach")
    public ResponseEntity<ApiResponse<CpnService.AiCoachInsight>> aiCoach(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long userId) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                cpnService.buildAiCoachInsights(user.getId(), principal.getCommunityId(), userId)));
    }
}
