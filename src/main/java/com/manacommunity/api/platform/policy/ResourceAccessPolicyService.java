package com.manacommunity.api.platform.policy;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Enforces visibility-tier invariants for cross-community and public discovery.
 * Sensitive society-internal resource types can never be escalated to {@code PUBLIC}.
 */
@Service
@RequiredArgsConstructor
public class ResourceAccessPolicyService {

    public static final Set<String> VALID_TIERS = Set.of(
            ResourceAccessPolicy.TIER_PRIVATE,
            ResourceAccessPolicy.TIER_COMMUNITY_ONLY,
            ResourceAccessPolicy.TIER_INVITE_ONLY,
            ResourceAccessPolicy.TIER_NETWORK_ONLY,
            ResourceAccessPolicy.TIER_PUBLIC
    );

    /** Resource types that must never be publicly discoverable under any policy row. */
    public static final Set<String> NEVER_PUBLIC_TYPES = Set.of(
            "PERSON",
            "DOCUMENT",
            "RESIDENT",
            "VISITOR",
            "HELP_DESK",
            "FINANCE",
            "VOTE",
            "NOTICE",
            "BILL"
    );

    private final ResourceAccessPolicyRepository repository;

    public static String normalizeType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("resourceType is required");
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    public static String normalizeTier(String raw) {
        if (raw == null || raw.isBlank()) {
            return ResourceAccessPolicy.TIER_COMMUNITY_ONLY;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_TIERS.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported visibilityTier: " + raw);
        }
        return normalized;
    }

    public static boolean isPublicAllowed(String resourceType) {
        return resourceType != null && !NEVER_PUBLIC_TYPES.contains(resourceType.trim().toUpperCase(Locale.ROOT));
    }

    @Transactional(readOnly = true)
    public Optional<ResourceAccessPolicy> getPolicy(String resourceType, Long resourceId) {
        return repository.findByResourceTypeAndResourceId(normalizeType(resourceType), resourceId);
    }

    @Transactional(readOnly = true)
    public String effectiveTier(String resourceType, Long resourceId) {
        String type = normalizeType(resourceType);
        String tier = repository.findByResourceTypeAndResourceId(type, resourceId)
                .map(ResourceAccessPolicy::getVisibilityTier)
                .orElse(ResourceAccessPolicy.TIER_COMMUNITY_ONLY);
        if (ResourceAccessPolicy.TIER_PUBLIC.equals(tier) && !isPublicAllowed(type)) {
            return ResourceAccessPolicy.TIER_COMMUNITY_ONLY;
        }
        return tier;
    }

    @Transactional
    public ResourceAccessPolicy upsert(
            String resourceType,
            Long resourceId,
            Long ownerCommunityId,
            Long callerCommunityId,
            boolean isSuperAdmin,
            String visibilityTier,
            Boolean allowExternal,
            Integer maxExternal,
            String allowedCities,
            String allowedPincodes
    ) {
        String type = normalizeType(resourceType);
        if (resourceId == null) {
            throw new IllegalArgumentException("resourceId is required");
        }
        String tier = normalizeTier(visibilityTier);
        if (ResourceAccessPolicy.TIER_PUBLIC.equals(tier) && !isPublicAllowed(type)) {
            throw new IllegalArgumentException("Resource type " + type + " cannot be marked PUBLIC");
        }
        if (maxExternal != null && maxExternal < 0) {
            throw new IllegalArgumentException("maxExternal cannot be negative");
        }

        ResourceAccessPolicy policy = repository.findByResourceTypeAndResourceId(type, resourceId)
                .orElseGet(() -> ResourceAccessPolicy.builder()
                        .resourceType(type)
                        .resourceId(resourceId)
                        .ownerCommunityId(ownerCommunityId)
                        .build());

        Long effectiveOwner = policy.getOwnerCommunityId() != null ? policy.getOwnerCommunityId() : ownerCommunityId;
        if (!isSuperAdmin) {
            if (callerCommunityId == null || effectiveOwner == null || !callerCommunityId.equals(effectiveOwner)) {
                throw new AccessDeniedException("Not authorized to manage policy for another community's resource");
            }
        }
        if (policy.getOwnerCommunityId() == null) {
            policy.setOwnerCommunityId(effectiveOwner);
        }
        policy.setVisibilityTier(tier);
        policy.setAllowExternal(Boolean.TRUE.equals(allowExternal));
        policy.setMaxExternal(maxExternal);
        policy.setAllowedCities(allowedCities);
        policy.setAllowedPincodes(allowedPincodes);
        policy.setUpdatedAt(Instant.now());
        return repository.save(policy);
    }
}
