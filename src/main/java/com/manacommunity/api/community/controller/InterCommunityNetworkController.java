package com.manacommunity.api.community.controller;

import com.manacommunity.api.dto.PostResponse;
import com.manacommunity.api.identity.portability.entity.CommunityFederationLink;
import com.manacommunity.api.identity.portability.service.ResidentPortabilityService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.service.FeedService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * Inter-community network API: directory discovery, community federation links,
 * and cross-community public/federated social feed.
 */
@RestController
@RequestMapping({"/api/v1/inter-community", "/api/inter-community"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class InterCommunityNetworkController {

    private final CommunityRepository communityRepository;
    private final ResidentPortabilityService portabilityService;
    private final FeedService feedService;
    private final LoggedInUserService loggedInUserService;

    public record InterCommunityDirectoryItem(
            Long id,
            String name,
            String type,
            String subtype,
            String city,
            String state,
            String area,
            String connectionStatus,
            Long linkId
    ) {}

    public record ConnectCommunityRequest(Long targetCommunityId, String linkType) {}

    @GetMapping("/directory")
    public ResponseEntity<ApiResponse<List<InterCommunityDirectoryItem>>> directory(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String q,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long myCommunityId = caller.getCommunity() != null ? caller.getCommunity().getId() : principal.getCommunityId();

        Map<Long, CommunityFederationLink> linksByPartner = new HashMap<>();
        if (myCommunityId != null) {
            for (CommunityFederationLink link : portabilityService.getFederatedCommunities(myCommunityId)) {
                Long partnerId = myCommunityId.equals(link.getCommunityIdA()) ? link.getCommunityIdB() : link.getCommunityIdA();
                linksByPartner.put(partnerId, link);
            }
        }

        List<Community> communities = (type != null && !type.isBlank())
                ? communityRepository.findByActiveTrueAndTypeIgnoreCaseOrderByNameAsc(type.trim())
                : communityRepository.findByActiveTrueOrderByNameAsc();

        String cleanCity = city == null ? "" : city.trim().toLowerCase(Locale.ROOT);
        String cleanQuery = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);

        List<InterCommunityDirectoryItem> items = communities.stream()
                .filter(c -> myCommunityId == null || !myCommunityId.equals(c.getId()))
                .filter(c -> cleanCity.isEmpty() || (c.getCity() != null && c.getCity().toLowerCase(Locale.ROOT).contains(cleanCity)))
                .filter(c -> cleanQuery.isEmpty()
                        || (c.getName() != null && c.getName().toLowerCase(Locale.ROOT).contains(cleanQuery))
                        || (c.getArea() != null && c.getArea().toLowerCase(Locale.ROOT).contains(cleanQuery)))
                .map(c -> {
                    CommunityFederationLink link = linksByPartner.get(c.getId());
                    return new InterCommunityDirectoryItem(
                            c.getId(), c.getName(), c.getType(), c.getSubtype(),
                            c.getCity(), c.getState(), c.getArea(),
                            link != null ? link.getStatus() : "NONE",
                            link != null ? link.getId() : null
                    );
                })
                .toList();

        return ResponseEntity.ok(ApiResponse.ok(items));
    }

    @GetMapping("/links")
    public ResponseEntity<ApiResponse<List<CommunityFederationLink>>> links(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long myCommunityId = caller.getCommunity() != null ? caller.getCommunity().getId() : principal.getCommunityId();
        return ResponseEntity.ok(ApiResponse.ok(portabilityService.getFederatedCommunities(myCommunityId)));
    }

    @PostMapping("/links/connect")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<ApiResponse<CommunityFederationLink>> connect(
            @RequestBody ConnectCommunityRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long myCommunityId = caller.getCommunity() != null ? caller.getCommunity().getId() : principal.getCommunityId();
        String linkType = (request.linkType() == null || request.linkType().isBlank())
                ? "SOCIAL_NETWORK"
                : request.linkType().trim().toUpperCase(Locale.ROOT);
        CommunityFederationLink link = portabilityService.initiateFederation(
                myCommunityId, request.targetCommunityId(), linkType, caller.getId());
        return ResponseEntity.ok(ApiResponse.ok(link, "Inter-community link requested"));
    }

    @PutMapping("/links/{id}/approve")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<ApiResponse<CommunityFederationLink>> approve(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long myCommunityId = caller.getCommunity() != null ? caller.getCommunity().getId() : principal.getCommunityId();
        boolean superAdmin = caller.hasRole("SUPER_ADMIN");
        CommunityFederationLink link = portabilityService.approveFederation(id, myCommunityId, caller.getId(), superAdmin);
        return ResponseEntity.ok(ApiResponse.ok(link, "Inter-community link activated"));
    }

    @GetMapping("/feed")
    public ResponseEntity<Page<PostResponse>> interCommunityFeed(
            @RequestParam(defaultValue = "true") boolean includeAllPublic,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        Long myCommunityId = caller.getCommunity() != null ? caller.getCommunity().getId() : principal.getCommunityId();
        Set<Long> partners = portabilityService.getActiveFederatedPartnerIds(myCommunityId, null);
        int safeSize = Math.min(Math.max(size, 1), 50);
        return ResponseEntity.ok(feedService.getInterCommunityFeed(
                caller, partners, includeAllPublic, Math.max(page, 0), safeSize));
    }
}
