package com.manacommunity.api.sports.controller;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.SportsMatchResponse;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.sports.scheduler.SportsTournamentSchedulerService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.LoggedInUserService.ResolvedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.manacommunity.api.user.model.AppUser;
import static com.manacommunity.api.constants.PermissionConstants.*;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;

@RestController
@RequestMapping("/api/sports")
@RequiredArgsConstructor
public class SportsAdminMatchController {

    private final SportsTournamentMatchRepository matchRepo;
    private final SportsTournamentSchedulerService schedulerService;
    private final LoggedInUserService loggedInUserService;
    private final com.manacommunity.api.service.PermissionCheckService permissionCheckService;
    private final com.manacommunity.api.sports.service.SportsFeedService feedService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsLiveScoreCacheService liveScoreCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsAnalyticsCacheService analyticsCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsDashboardCacheService dashboardCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsFanPicksService fanPicksService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsMessagePublisher sqsMessagePublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsProperties sqsProperties;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsScoringAuthorizationService scoringAuthorizationService;

    @GetMapping("/matches")
    @Transactional(readOnly = true)
    public ResponseEntity<PagedResponse<SportsMatchResponse>> getMatches(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (!ctx.superAdmin() && ctx.communityId() == null) {
            return ResponseEntity.ok(PagedResponse.empty());
        }
        int safeSize = Math.min(Math.max(size, 1), 200);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), safeSize,
                Sort.by("scheduledAt").descending());

        Page<SportsTournamentMatch> matchPage;
        if (status != null && !status.isBlank()) {
            MatchStatus matchStatus = MatchStatus.valueOf(status.toUpperCase());
            matchPage = ctx.superAdmin()
                    ? matchRepo.findAll(pageable)
                    : matchRepo.findPageByCommunityIdAndStatus(ctx.communityId(), matchStatus, pageable);
        } else {
            matchPage = ctx.superAdmin()
                    ? matchRepo.findAll(pageable)
                    : matchRepo.findPageByCommunityId(ctx.communityId(), pageable);
        }
        boolean admin = isSportsAdmin(principal);
        List<SportsMatchResponse> filtered = matchPage.getContent().stream()
                .filter(m -> admin || (m.getStatus() != MatchStatus.DRAFT && (m.getConfig() == null || m.getConfig().getStatus() != com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.DRAFT)))
                .map(schedulerService::toMatchResponse)
                .toList();
        return ResponseEntity.ok(new PagedResponse<>(
                filtered,
                matchPage.getNumber(),
                matchPage.getSize(),
                admin ? matchPage.getTotalElements() : (long) filtered.size(),
                matchPage.getTotalPages()
        ));
    }

    @GetMapping("/matches/live")
    @Transactional(readOnly = true)
    public ResponseEntity<List<SportsMatchResponse>> getLiveMatches(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (!ctx.superAdmin() && ctx.communityId() == null) {
            return ResponseEntity.ok(List.of());
        }
        List<SportsTournamentMatch> live = ctx.superAdmin()
                ? matchRepo.findAll().stream()
                        .filter(m -> m.getStatus() == MatchStatus.LIVE).toList()
                : matchRepo.findLiveByCommunityId(ctx.communityId());
        return ResponseEntity.ok(live.stream().map(schedulerService::toMatchResponse).toList());
    }

    @PutMapping("/matches/{matchId}/status")
    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<SportsMatchResponse> updateMatchStatus(
            @PathVariable Long matchId,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        AppUser actor = loggedInUserService.resolve(principal);
        if (scoringAuthorizationService != null && actor != null) {
            scoringAuthorizationService.validateScorerForMatch(matchId, actor.getId());
        }
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        String statusStr = body.get("status");
        if (statusStr != null && !statusStr.isBlank()) {
            MatchStatus nextStatus = MatchStatus.valueOf(statusStr.toUpperCase());
            match.setStatus(nextStatus);
            if (nextStatus == MatchStatus.LIVE && match.getStartedAt() == null) {
                match.setStartedAt(LocalDateTime.now());
            }
            match = matchRepo.save(match);
            if (liveScoreCacheService != null) {
                if (match.getStatus() == MatchStatus.COMPLETED) {
                    liveScoreCacheService.cleanupOnMatchCompleted(matchId);
                } else {
                    liveScoreCacheService.invalidate(matchId);
                }
            }
            if (analyticsCacheService != null && match.getStatus() == MatchStatus.COMPLETED) {
                analyticsCacheService.invalidateAll();
            }
            if (dashboardCacheService != null) {
                dashboardCacheService.invalidateAll();
            }
            if (fanPicksService != null) {
                fanPicksService.resolvePicksForMatch(matchId);
            }
            if (sqsMessagePublisher != null && sqsProperties != null && match.getStatus() == MatchStatus.COMPLETED) {
                sqsMessagePublisher.publishAfterCommit(
                        sqsProperties.getQueues().getSportsEvents(),
                        "MATCH_RESULT_FEED_POST",
                        Map.of("matchId", matchId),
                        () -> feedService.publishCompletedMatchPost(matchId)
                );
            }
            feedService.broadcastLiveFeedUpdate();
        }
        return ResponseEntity.ok(schedulerService.toMatchResponse(match));
    }

    private boolean isSportsAdmin(UserPrincipal principal) {
        if (principal == null) return false;
        if (principal.getUser() != null) {
            AppUser u = principal.getUser();
            if (u.hasRole(ROLE_SUPER_ADMIN)
                    || u.hasRole(ROLE_ADMIN)
                    || u.hasRole(ROLE_COMMUNITY_ADMIN)
                    || u.hasRole(ROLE_SPORTS_ADMIN)) {
                return true;
            }
        }
        return principal.getAuthorities() != null && principal.getAuthorities().stream().anyMatch(a -> {
            String role = a.getAuthority().toUpperCase();
            return role.contains("ADMIN") || role.contains("SPORTS_ADMIN");
        });
    }
}
