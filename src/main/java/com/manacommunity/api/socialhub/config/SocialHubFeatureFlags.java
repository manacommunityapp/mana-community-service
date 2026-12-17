package com.manacommunity.api.socialhub.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Rollout switches for the canonical Social Hub API. All switches default to
 * disabled so the additive schema can be deployed safely before clients are
 * switched over.
 *
 * <p>Properties:</p>
 * <ul>
 *   <li>{@code social.hub.enabled} (default false) - master switch</li>
 *   <li>{@code social.hub.allowed-communities} - optional comma-separated community IDs;
 *       when omitted, all communities are allowed once the master switch is on</li>
 *   <li>{@code social.hub.canonical-read-enabled} (default false)</li>
 *   <li>{@code social.hub.canonical-write-enabled} (default false)</li>
 *   <li>{@code social.hub.capability-read-allowed} - optional comma-separated capability codes;
 *       when omitted, all capabilities are readable once canonical reads are on</li>
 *   <li>{@code social.hub.capability-write-allowed} - optional comma-separated capability codes</li>
 * </ul>
 */
@Component
public class SocialHubFeatureFlags {

    private final boolean enabled;
    private final boolean canonicalReadEnabled;
    private final boolean canonicalWriteEnabled;
    private final Set<Long> allowedCommunities;
    private final Set<String> capabilityReadAllowed;
    private final Set<String> capabilityWriteAllowed;

    public SocialHubFeatureFlags(
            @Value("${social.hub.enabled:false}") boolean enabled,
            @Value("${social.hub.allowed-communities:}") String allowedCommunities,
            @Value("${social.hub.canonical-read-enabled:false}") boolean canonicalReadEnabled,
            @Value("${social.hub.canonical-write-enabled:false}") boolean canonicalWriteEnabled,
            @Value("${social.hub.capability-read-allowed:}") String capabilityReadAllowed,
            @Value("${social.hub.capability-write-allowed:}") String capabilityWriteAllowed
    ) {
        this.enabled = enabled;
        this.canonicalReadEnabled = canonicalReadEnabled;
        this.canonicalWriteEnabled = canonicalWriteEnabled;
        this.allowedCommunities = parseLongs(allowedCommunities);
        this.capabilityReadAllowed = parseCapabilities(capabilityReadAllowed);
        this.capabilityWriteAllowed = parseCapabilities(capabilityWriteAllowed);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isCommunityEnabled(Long communityId) {
        if (!enabled || communityId == null) {
            return false;
        }
        return allowedCommunities.isEmpty() || allowedCommunities.contains(communityId);
    }

    public boolean isReadEnabled(Long communityId) {
        return canonicalReadEnabled && isCommunityEnabled(communityId);
    }

    public boolean isWriteEnabled(Long communityId) {
        return canonicalWriteEnabled && isCommunityEnabled(communityId);
    }

    public void assertReadAllowed(Long communityId) {
        if (!isReadEnabled(communityId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Social Hub read API is not enabled for this community");
        }
    }

    public void assertWriteAllowed(Long communityId) {
        if (!isWriteEnabled(communityId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Social Hub write API is not enabled for this community");
        }
    }

    public boolean isCapabilityReadEnabled(Long communityId, String capabilityCode) {
        if (!isReadEnabled(communityId)) {
            return false;
        }
        return capabilityReadAllowed.isEmpty()
                || (capabilityCode != null && capabilityReadAllowed.contains(capabilityCode.toUpperCase(Locale.ROOT)));
    }

    public boolean isCapabilityWriteEnabled(Long communityId, String capabilityCode) {
        if (!isWriteEnabled(communityId)) {
            return false;
        }
        return capabilityWriteAllowed.isEmpty()
                || (capabilityCode != null && capabilityWriteAllowed.contains(capabilityCode.toUpperCase(Locale.ROOT)));
    }

    public void assertCapabilityReadAllowed(Long communityId, String capabilityCode) {
        if (!isCapabilityReadEnabled(communityId, capabilityCode)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Social Hub capability is not enabled for this community: " + capabilityCode);
        }
    }

    public void assertCapabilityWriteAllowed(Long communityId, String capabilityCode) {
        if (!isCapabilityWriteEnabled(communityId, capabilityCode)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Social Hub capability is not enabled for this community: " + capabilityCode);
        }
    }

    private static Set<Long> parseLongs(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::valueOf)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Set<String> parseCapabilities(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }
}
