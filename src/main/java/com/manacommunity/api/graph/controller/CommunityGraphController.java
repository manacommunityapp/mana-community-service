package com.manacommunity.api.graph.controller;

import com.manacommunity.api.graph.entity.UserConnection;
import com.manacommunity.api.graph.repository.UserConnectionRepository;
import com.manacommunity.api.intelligence.dto.*;
import com.manacommunity.api.intelligence.service.ManaIntelligenceService;
import com.manacommunity.api.privacy.UserPrivacySettingsService;
import com.manacommunity.api.privacy.dto.UserPrivacySettingsDto;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping({"/api/community-graph", "/api/api/community-graph", "/community-graph"})
@RequiredArgsConstructor
public class CommunityGraphController {

    private final AppUserRepository appUserRepo;
    private final LoggedInUserService loggedInUserService;
    private final ManaIntelligenceService intelligenceService;

    @Autowired(required = false)
    private UserConnectionRepository connectionRepo;

    @Autowired(required = false)
    private UserPrivacySettingsService privacySettingsService;

    private UserPrivacySettingsDto resolvePrivacy(Long userId) {
        if (privacySettingsService == null || userId == null) {
            return null;
        }
        return privacySettingsService.getSettings(userId);
    }

    private boolean isDiscoverable(AppUser candidate, String query) {
        UserPrivacySettingsDto privacy = resolvePrivacy(candidate.getId());
        if (privacy != null && "PRIVATE".equalsIgnoreCase(privacy.getActivityVisibility())) {
            return false;
        }
        if (query == null || query.isEmpty()) {
            return true;
        }
        boolean nameMatch = candidate.getFullName() != null && candidate.getFullName().toLowerCase().contains(query);
        boolean flatVisible = privacy == null || Boolean.TRUE.equals(privacy.getShowFlatInDirectory());
        boolean flatMatch = flatVisible && candidate.getFlatNo() != null && candidate.getFlatNo().toLowerCase().contains(query);
        return nameMatch || flatMatch;
    }

    private String sanitizeFlatNumber(AppUser candidate) {
        UserPrivacySettingsDto privacy = resolvePrivacy(candidate.getId());
        if (privacy != null && !Boolean.TRUE.equals(privacy.getShowFlatInDirectory())) {
            return null;
        }
        return candidate.getFlatNo();
    }

    @GetMapping("/discover")
    public ResponseEntity<Map<String, Object>> discover(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser me = loggedInUserService.resolve(principal);
        if (me.getCommunity() == null) {
            return ResponseEntity.ok(Map.of("neighbors", List.of(), "clubs", List.of()));
        }
        Long communityId = me.getCommunity().getId();

        List<Map<String, Object>> neighbors = getNeighborProfiles(me, communityId);

        return ResponseEntity.ok(Map.of(
                "neighbors", neighbors,
                "clubs", List.of()
        ));
    }

    @GetMapping("/discover/search")
    public ResponseEntity<?> searchMembers(
            @RequestParam(value = "q", required = false) String query,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser me = loggedInUserService.resolve(principal);
        if (me.getCommunity() == null) {
            return ResponseEntity.ok(Map.of("results", List.of()));
        }
        Long communityId = me.getCommunity().getId();
        String q = query != null ? query.toLowerCase() : "";

        List<Map<String, Object>> results = appUserRepo
                .findByCommunityIdAndIsActiveTrue(communityId)
                .stream()
                .filter(u -> !u.getId().equals(me.getId()))
                .filter(u -> isDiscoverable(u, q))
                .limit(30)
                .map(u -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", u.getId());
                    m.put("name", u.getFullName());
                    m.put("flatNumber", sanitizeFlatNumber(u));
                    m.put("profileImageUrl", u.getProfilePicUrl());
                    m.put("type", "PERSON");
                    return m;
                })
                .toList();

        return ResponseEntity.ok(Map.of("results", results));
    }

    @GetMapping("/discover/skills")
    public ResponseEntity<?> getSkillDirectory(
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        return ResponseEntity.ok(List.of());
    }

    @GetMapping("/relationships")
    public ResponseEntity<List<Map<String, Object>>> getRelationships(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser me = loggedInUserService.resolve(principal);
        if (connectionRepo == null) {
            return ResponseEntity.ok(List.of());
        }
        Long myCommunityId = me.getCommunity() != null ? me.getCommunity().getId() : null;
        List<Map<String, Object>> list = connectionRepo.findActiveConnectionsForUser(me.getId()).stream()
                .map(conn -> {
                    Long otherId = Objects.equals(conn.getRequesterId(), me.getId())
                            ? conn.getAddresseeId()
                            : conn.getRequesterId();
                    AppUser other = appUserRepo.findById(otherId).orElse(null);
                    Long otherCommunityId = other != null && other.getCommunity() != null
                            ? other.getCommunity().getId()
                            : null;
                    boolean alumniOrInterCommunity = conn.getOriginCommunityId() != null
                            && (!Objects.equals(conn.getOriginCommunityId(), otherCommunityId)
                                || !Objects.equals(conn.getOriginCommunityId(), myCommunityId));
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("connectionId", conn.getId());
                    m.put("targetUserId", otherId);
                    m.put("targetName", other != null ? other.getFullName() : "Member #" + otherId);
                    m.put("status", conn.getStatus());
                    m.put("originCommunityId", conn.getOriginCommunityId());
                    m.put("retainOnMoveOut", Boolean.TRUE.equals(conn.getRetainOnMoveOut()));
                    m.put("isAlumniOrExternal", alumniOrInterCommunity);
                    return m;
                })
                .toList();
        return ResponseEntity.ok(list);
    }

    @GetMapping("/recommendations/feed")
    public ResponseEntity<Map<String, Object>> getRecommendationsFeed(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<RecommendationCardDto> feed = intelligenceService.getPersonalizedFeed(user);
        return ResponseEntity.ok(Map.of("recommendations", feed, "total", feed.size()));
    }

    @GetMapping("/omnisearch")
    public ResponseEntity<OmniSearchResponseDto> omniSearch(
            @RequestParam(required = false, defaultValue = "") String q,
            @RequestParam(required = false, defaultValue = "6") int limit,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(intelligenceService.omniSearch(user, q, limit));
    }

    @GetMapping("/privacy/visibility")
    public ResponseEntity<Map<String, Object>> getVisibility(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser me = loggedInUserService.resolve(principal);
        UserPrivacySettingsDto settings = resolvePrivacy(me.getId());
        if (settings == null) {
            return ResponseEntity.ok(Map.of(
                    "visibility", "COMMUNITY",
                    "profileVisible", true,
                    "showInSearch", true,
                    "showSkills", true));
        }
        String vis = settings.getActivityVisibility() != null ? settings.getActivityVisibility() : "COMMUNITY";
        boolean visible = !"PRIVATE".equalsIgnoreCase(vis);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("visibility", vis);
        m.put("profileVisible", visible);
        m.put("showInSearch", visible);
        m.put("showSkills", visible);
        m.put("showFlatInDirectory", Boolean.TRUE.equals(settings.getShowFlatInDirectory()));
        m.put("showPhoneToNeighbours", Boolean.TRUE.equals(settings.getShowPhoneToNeighbours()));
        m.put("showEmailToNeighbours", Boolean.TRUE.equals(settings.getShowEmailToNeighbours()));
        return ResponseEntity.ok(m);
    }

    @PutMapping("/privacy/visibility")
    public ResponseEntity<CommunityProfileDto> updateVisibility(
            @Valid @RequestBody UpdateVisibilityRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(intelligenceService.updateVisibility(user, request));
    }

    @PostMapping({"/connect/{targetUserId}", "/relationships"})
    public ResponseEntity<?> connectWithNeighbor(
            @PathVariable(required = false) Long targetUserId,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser me = loggedInUserService.resolve(principal);
        Long target = targetUserId;
        if (target == null && body != null) {
            Object tid = body.get("targetId");
            if (tid instanceof Number) target = ((Number) tid).longValue();
            else if (tid != null) target = Long.parseLong(tid.toString());
        }
        if (target == null || target.equals(me.getId())) {
            throw new IllegalArgumentException("Valid targetUserId distinct from caller is required");
        }
        boolean retainOnMoveOut = body == null || body.get("retainOnMoveOut") == null
                || Boolean.parseBoolean(body.get("retainOnMoveOut").toString());

        Map<String, Object> result = new LinkedHashMap<>();
        if (connectionRepo != null) {
            final Long targetId = target;
            Optional<UserConnection> existing = connectionRepo.findBetweenUsers(me.getId(), targetId);
            UserConnection saved = existing.orElseGet(() -> UserConnection.builder()
                    .requesterId(me.getId())
                    .addresseeId(targetId)
                    .originCommunityId(me.getCommunity() != null ? me.getCommunity().getId() : null)
                    .status("CONNECTED")
                    .retainOnMoveOut(retainOnMoveOut)
                    .build());
            if ("BLOCKED".equalsIgnoreCase(saved.getStatus())) {
                throw new SecurityException("Cannot connect with a blocked user");
            }
            saved.setStatus("CONNECTED");
            saved.setRetainOnMoveOut(retainOnMoveOut);
            saved = connectionRepo.save(saved);
            result.put("connectionId", saved.getId());
            result.put("originCommunityId", saved.getOriginCommunityId());
            result.put("retainOnMoveOut", Boolean.TRUE.equals(saved.getRetainOnMoveOut()));
        }
        result.put("status", "CONNECTED");
        result.put("targetUserId", target);
        return ResponseEntity.ok(result);
    }

    private List<Map<String, Object>> getNeighborProfiles(AppUser me, Long communityId) {
        return appUserRepo
                .findByCommunityIdAndIsActiveTrue(communityId)
                .stream()
                .filter(u -> !u.getId().equals(me.getId()))
                .filter(u -> isDiscoverable(u, null))
                .limit(50)
                .map(u -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", u.getId());
                    m.put("name", u.getFullName());
                    m.put("flatNumber", sanitizeFlatNumber(u));
                    m.put("profileImageUrl", u.getProfilePicUrl());
                    m.put("interests", List.of());
                    m.put("mutualConnections", 0);
                    return m;
                })
                .toList();
    }
}
