package com.manacommunity.api.socialhub.config;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.service.CommunityModuleService;
import org.springframework.beans.factory.annotation.Autowired;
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
 *   <li>{@code social.hub.compat-read-enabled} (default false) - legacy read endpoints delegate
 *       to unified hub read models through the legacy ID mapping. Requires canonical reads.</li>
 *   <li>{@code social.hub.dual-run-enabled} (default false) - legacy read endpoints also run the
 *       unified projection and log mismatches without changing the legacy response. Requires
 *       canonical reads.</li>
 * </ul>
 */
@Component
public class SocialHubFeatureFlags {

    private final boolean enabled;
    private final boolean canonicalReadEnabled;
    private final boolean canonicalWriteEnabled;
    private final boolean compatReadEnabled;
    private final boolean dualRunEnabled;
    private final boolean personalCirclesEnabled;
    private final Set<Long> allowedCommunities;
    private final Set<String> capabilityReadAllowed;
    private final Set<String> capabilityWriteAllowed;
    private final CommunityModuleService communityModuleService;

    /**
     * Backward-compatible constructor used by existing unit tests; compatibility
     * and dual-run switches default to off.
     */
    public SocialHubFeatureFlags(
            boolean enabled,
            String allowedCommunities,
            boolean canonicalReadEnabled,
            boolean canonicalWriteEnabled,
            String capabilityReadAllowed,
            String capabilityWriteAllowed
    ) {
        this(enabled, allowedCommunities, canonicalReadEnabled, canonicalWriteEnabled, false, false,
                capabilityReadAllowed, capabilityWriteAllowed, null);
    }

    /**
     * Backward-compatible constructor for unit tests verifying compat/dual-run
     * switches without a Spring {@link CommunityModuleService}.
     */
    public SocialHubFeatureFlags(
            boolean enabled,
            String allowedCommunities,
            boolean canonicalReadEnabled,
            boolean canonicalWriteEnabled,
            boolean compatReadEnabled,
            boolean dualRunEnabled,
            String capabilityReadAllowed,
            String capabilityWriteAllowed
    ) {
        this(enabled, allowedCommunities, canonicalReadEnabled, canonicalWriteEnabled,
                compatReadEnabled, dualRunEnabled, capabilityReadAllowed, capabilityWriteAllowed, null);
    }

    @Autowired
    public SocialHubFeatureFlags(
            @Value("${social.hub.enabled:false}") boolean enabled,
            @Value("${social.hub.allowed-communities:}") String allowedCommunities,
            @Value("${social.hub.canonical-read-enabled:false}") boolean canonicalReadEnabled,
            @Value("${social.hub.canonical-write-enabled:false}") boolean canonicalWriteEnabled,
            @Value("${social.hub.compat-read-enabled:false}") boolean compatReadEnabled,
            @Value("${social.hub.dual-run-enabled:false}") boolean dualRunEnabled,
            @Value("${social.hub.capability-read-allowed:}") String capabilityReadAllowed,
            @Value("${social.hub.capability-write-allowed:}") String capabilityWriteAllowed,
            CommunityModuleService communityModuleService
    ) {
        this.enabled = enabled;
        this.canonicalReadEnabled = canonicalReadEnabled;
        this.canonicalWriteEnabled = canonicalWriteEnabled;
        this.compatReadEnabled = compatReadEnabled;
        this.dualRunEnabled = dualRunEnabled;
        this.personalCirclesEnabled = true;
        this.allowedCommunities = parseLongs(allowedCommunities);
        this.capabilityReadAllowed = parseCapabilities(capabilityReadAllowed);
        this.capabilityWriteAllowed = parseCapabilities(capabilityWriteAllowed);
        this.communityModuleService = communityModuleService;
    }

    public boolean isEnabled() {
        return enabled;
    }

    private boolean isAdminHubModuleEnabled(Long communityId) {
        return communityId != null
                && communityModuleService != null
                && communityModuleService.isModuleEnabled(communityId, ModuleConstants.MODULE_SOCIAL_CIRCLES);
    }

    public boolean isCommunityEnabled(Long communityId) {
        if (communityId == null) {
            return communityModuleService != null ? personalCirclesEnabled : enabled;
        }
        if (communityModuleService != null) {
            if (!isAdminHubModuleEnabled(communityId)) {
                return false;
            }
            return allowedCommunities.isEmpty() || allowedCommunities.contains(communityId);
        }
        if (!enabled) {
            return false;
        }
        return allowedCommunities.isEmpty() || allowedCommunities.contains(communityId);
    }

    public boolean isReadEnabled(Long communityId) {
        if (communityModuleService != null) {
            return isCommunityEnabled(communityId);
        }
        return canonicalReadEnabled && isCommunityEnabled(communityId);
    }

    public boolean isWriteEnabled(Long communityId) {
        if (communityModuleService != null) {
            return isCommunityEnabled(communityId);
        }
        return canonicalWriteEnabled && isCommunityEnabled(communityId);
    }

    /**
     * Legacy read compatibility facade is only active for communities that are
     * already allowed to read the canonical Social Hub model.
     */
    public boolean isCompatReadEnabled(Long communityId) {
        return compatReadEnabled && isReadEnabled(communityId);
    }

    /**
     * Dual-run comparisons are only active where canonical reads are enabled so
     * the unified projection can be evaluated safely without changing legacy
     * responses.
     */
    public boolean isDualRunEnabled(Long communityId) {
        return dualRunEnabled && isReadEnabled(communityId);
    }

    public boolean isCompatReadSwitchOn() {
        return compatReadEnabled;
    }

    public boolean isDualRunSwitchOn() {
        return dualRunEnabled;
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
