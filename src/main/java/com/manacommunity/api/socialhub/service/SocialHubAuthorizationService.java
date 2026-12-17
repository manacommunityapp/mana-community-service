package com.manacommunity.api.socialhub.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.socialhub.entity.SocialCircle;
import com.manacommunity.api.socialhub.entity.SocialCircleCapability;
import com.manacommunity.api.socialhub.entity.SocialCircleMember;
import com.manacommunity.api.socialhub.repository.SocialCircleCapabilityRepository;
import com.manacommunity.api.socialhub.repository.SocialCircleMemberRepository;
import com.manacommunity.api.socialhub.repository.SocialCircleRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SocialHubAuthorizationService {

    private static final Set<String> ADMIN_ROLES = Set.of("OWNER", "ADMIN");

    private final SocialCircleRepository circleRepository;
    private final SocialCircleMemberRepository memberRepository;
    private final SocialCircleCapabilityRepository capabilityRepository;

    public SocialCircle getCircleOrThrow(Long circleId) {
        if (circleId == null) {
            throw new IllegalArgumentException("circleId is required");
        }
        return circleRepository.findByIdAndDeletedAtIsNull(circleId)
                .orElseThrow(() -> new ResourceNotFoundException("Social Circle", circleId));
    }

    public SocialCircle getActiveCircle(Long circleId) {
        SocialCircle circle = getCircleOrThrow(circleId);
        if (!"ACTIVE".equalsIgnoreCase(circle.getStatus())) {
            throw new IllegalStateException("Circle is not active");
        }
        return circle;
    }

    public Long requireCommunityId(AppUser user) {
        if (user == null || user.getId() == null) {
            throw new SecurityException("Authenticated user is required");
        }
        if (user.getCommunity() == null || user.getCommunity().getId() == null
                || user.getCommunity().getId() <= 0) {
            throw new SecurityException("Verified community context is required");
        }
        return user.getCommunity().getId();
    }

    public Long circleCommunityId(SocialCircle circle) {
        if (circle.getCommunity() == null || circle.getCommunity().getId() == null) {
            throw new IllegalStateException("Circle community is missing");
        }
        return circle.getCommunity().getId();
    }

    public void assertSameCommunity(SocialCircle circle, AppUser user) {
        Long userCommunityId = requireCommunityId(user);
        if (!Objects.equals(userCommunityId, circleCommunityId(circle))) {
            throw new SecurityException("Circle belongs to another community");
        }
    }

    public Optional<SocialCircleMember> findActiveMember(Long circleId, Long userId) {
        if (circleId == null || userId == null) {
            return Optional.empty();
        }
        return memberRepository.findByCircleIdAndUser_Id(circleId, userId)
                .filter(m -> "ACTIVE".equalsIgnoreCase(m.getStatus()));
    }

    public String roleIfActive(Long circleId, Long userId) {
        return findActiveMember(circleId, userId)
                .map(SocialCircleMember::getRoleCode)
                .orElse(null);
    }

    public boolean isActiveMember(Long circleId, Long userId) {
        return findActiveMember(circleId, userId).isPresent();
    }

    public SocialCircleMember getActiveMember(Long circleId, Long userId) {
        if (userId == null) {
            throw new SecurityException("Authenticated user is required");
        }
        SocialCircleMember member = memberRepository.findByCircleIdAndUser_Id(circleId, userId)
                .orElseThrow(() -> new SecurityException("User is not a member of this circle"));
        if (!"ACTIVE".equalsIgnoreCase(member.getStatus())) {
            throw new SecurityException("User membership is not active in this circle");
        }
        return member;
    }

    public void assertMember(Long circleId, Long userId) {
        getActiveMember(circleId, userId);
    }

    public void assertAdminOrOwner(Long circleId, Long userId) {
        SocialCircleMember member = getActiveMember(circleId, userId);
        if (!ADMIN_ROLES.contains(member.getRoleCode())) {
            throw new SecurityException("Requires circle Admin or Owner role");
        }
    }

    public void assertOwner(Long circleId, Long userId) {
        SocialCircleMember member = getActiveMember(circleId, userId);
        if (!"OWNER".equals(member.getRoleCode())) {
            throw new SecurityException("Requires circle Owner role");
        }
    }

    /**
     * Active members can always view their circle. Non-members can only view
     * COMMUNITY_PUBLIC circles in their own community.
     */
    public void assertCanViewCircle(SocialCircle circle, AppUser viewer) {
        Long viewerCommunityId = requireCommunityId(viewer);
        if (findActiveMember(circle.getId(), viewer.getId()).isPresent()) {
            return;
        }
        if (!Objects.equals(viewerCommunityId, circleCommunityId(circle))) {
            throw new SecurityException("Circle belongs to another community");
        }
        if (!"COMMUNITY_PUBLIC".equalsIgnoreCase(circle.getPrivacyType())) {
            throw new SecurityException("User is not a member of this circle");
        }
        if (!"ACTIVE".equalsIgnoreCase(circle.getStatus())) {
            throw new SecurityException("Circle is not active");
        }
    }

    public void assertCapabilityEnabled(Long circleId, String capabilityCode) {
        SocialCircleCapability capability = capabilityRepository
                .findByCircleIdAndCapabilityCode(circleId, capabilityCode.toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new IllegalStateException("Capability is not enabled: " + capabilityCode));
        if (!Boolean.TRUE.equals(capability.getEnabled())) {
            throw new IllegalStateException("Capability is not enabled: " + capabilityCode);
        }
    }
}
