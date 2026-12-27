package com.manacommunity.api.security;

import com.manacommunity.api.marketplace.entity.MarketSellerProfile;
import com.manacommunity.api.marketplace.repository.MarketSellerRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.serviceplatform.entity.ServiceProvider;
import com.manacommunity.api.serviceplatform.entity.enums.VerificationStatus;
import com.manacommunity.api.serviceplatform.repository.ServiceProviderRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.manacommunity.api.constants.PermissionConstants.ROLE_SUPER_ADMIN;

/**
 * Authoritative service that resolves and verifies community and property
 * memberships for users across residential flats, service providers, and
 * marketplace seller profiles.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommunityMembershipService {

    private static final String MEMBERSHIP_REDIS_PREFIX = "auth:membership:";
    private static final String COMMUNITY_ORG_REDIS_PREFIX = "community:org:";
    private static final long LOCAL_MEMBERSHIP_TTL_MS = 60_000L;   // 60 seconds L1
    private static final long REDIS_MEMBERSHIP_TTL_MS = 120_000L;  // 2 minutes L2
    private static final long ORG_ID_CACHE_TTL_MS = 600_000L;      // 10 minutes
    private static final ObjectMapper CACHE_MAPPER = new ObjectMapper();

    private final AppUserRepository userRepository;
    private final FlatMembershipRepository flatMembershipRepository;
    private final CommunityRepository communityRepository;

    @Autowired(required = false)
    private ServiceProviderRepository serviceProviderRepository;

    @Autowired(required = false)
    private MarketSellerRepository marketSellerRepository;

    private StringRedisTemplate redisTemplate;

    @Value("${app.security.auth-cache.enabled:true}")
    private boolean authCacheEnabled = true;

    private record TimedMembershipSnapshot(long timestamp, MembershipSnapshot snapshot) {}
    private record TimedOrgId(long timestamp, Long orgId) {}

    public record FlatMembershipSummary(
            Long flatId,
            Long communityId,
            String communityName,
            String towerBlock,
            String flatNumber,
            String appAccessStatus,
            Boolean isPrimaryResident,
            String residentType
    ) {}

    public record CommunityRef(Long id, String name) {}

    public record MembershipSnapshot(
            List<FlatMembershipSummary> flats,
            List<CommunityRef> providerCommunities,
            List<CommunityRef> sellerCommunities
    ) {}

    private final ConcurrentHashMap<Long, TimedMembershipSnapshot> membershipCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, TimedOrgId> orgIdCache = new ConcurrentHashMap<>();

    @Autowired(required = false)
    public void setRedisTemplate(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void setServiceProviderRepository(ServiceProviderRepository serviceProviderRepository) {
        this.serviceProviderRepository = serviceProviderRepository;
    }

    public void setMarketSellerRepository(MarketSellerRepository marketSellerRepository) {
        this.marketSellerRepository = marketSellerRepository;
    }

    public void evictUserCache(Long userId) {
        if (userId == null) return;
        membershipCache.remove(userId);
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(MEMBERSHIP_REDIS_PREFIX + userId);
            } catch (Exception e) {
                log.debug("Redis delete failed for membership userId={}: {}", userId, e.getMessage());
            }
        }
    }

    public record CommunityRoleContext(
            Long communityId,
            String communityName,
            List<String> roles,
            List<String> flatNumbers,
            boolean isDefault,
            Long primaryFlatId,
            Long primaryTowerId,
            String primaryTowerBlock
    ) {
        public CommunityRoleContext(
                Long communityId,
                String communityName,
                List<String> roles,
                List<String> flatNumbers,
                boolean isDefault) {
            this(communityId, communityName, roles, flatNumbers, isDefault, null, null, null);
        }
    }

    public record ResidentUnitContext(
            Long communityId,
            Long towerId,
            String towerBlock,
            Long flatId,
            String flatNumber,
            boolean isPrimary
    ) {}

    /**
     * Derives a deterministic, canonical {@code towerId} for a `(communityId, towerBlock)` pair
     * when the schema stores tower/block as a string rather than a separate tower FK table.
     */
    public static Long computeTowerId(Long communityId, String towerBlock) {
        if (communityId == null || towerBlock == null || towerBlock.isBlank()) {
            return null;
        }
        String normalized = towerBlock.trim().toUpperCase(Locale.ROOT)
                .replaceAll("^TOWER\\s+", "")
                .replaceAll("^BLOCK\\s+", "");
        if (normalized.isEmpty()) {
            return null;
        }
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        String key = communityId + ":" + normalized;
        crc.update(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        long val = crc.getValue() & 0x7FFF_FFFFL;
        return val == 0L ? 1L : val;
    }

    /**
     * Returns the set of community IDs the given user is authorized to access:
     * direct AppUser community, active FlatMemberships, active ServiceProvider links,
     * and active MarketSellerProfile links.
     */
    @Transactional(readOnly = true)
    public Set<Long> getAuthorizedCommunityIds(AppUser user) {
        if (user == null) {
            return Collections.emptySet();
        }

        Set<Long> communityIds = new HashSet<>();

        // 1. Direct assigned community on AppUser
        if (user.getCommunity() != null && user.getCommunity().getId() != null) {
            communityIds.add(user.getCommunity().getId());
        }
        // The society the account's roles are held in stays open to it after it switches elsewhere.
        if (user.roleCommunity() != null) {
            communityIds.add(user.roleCommunity());
        }

        if (user.getId() != null) {
            MembershipSnapshot snapshot = loadMembershipSnapshot(user.getId());
            for (FlatMembershipSummary fm : snapshot.flats()) {
                if (!"REVOKED".equalsIgnoreCase(fm.appAccessStatus()) && fm.communityId() != null) {
                    communityIds.add(fm.communityId());
                }
            }
            for (CommunityRef c : snapshot.providerCommunities()) {
                if (c.id() != null) communityIds.add(c.id());
            }
            for (CommunityRef c : snapshot.sellerCommunities()) {
                if (c.id() != null) communityIds.add(c.id());
            }
        }

        return Collections.unmodifiableSet(communityIds);
    }

    /**
     * Resolves distinct roles specifically scoped to {@code targetCommunityId} so an Owner
     * in Community A does not leak Owner rights into Community B (where they are a Tenant)
     * or Community C (where they are a Vendor).
     */
    @Transactional(readOnly = true)
    public List<String> resolveRolesForCommunity(AppUser user, Long targetCommunityId) {
        if (user == null || targetCommunityId == null) {
            return Collections.emptyList();
        }
        Set<String> scoped = new LinkedHashSet<>();
        if (user.hasRole(ROLE_SUPER_ADMIN)) {
            scoped.add(ROLE_SUPER_ADMIN);
        }

        // Account roles count only in the society they are held in. Elsewhere it takes a role granted for that
        // society, apart from the everyday ones the account keeps wherever it has moved to.
        Long heldIn = user.roleCommunity();
        Long currentId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        String accountRoles = user.rolesIn(targetCommunityId);
        if (heldIn != null && accountRoles != null) {
            for (String rawRole : accountRoles.split(",")) {
                String normalized = rawRole.trim().toUpperCase(Locale.ROOT);
                boolean passingBy = !targetCommunityId.equals(heldIn) && !targetCommunityId.equals(currentId);
                if (!normalized.isEmpty() && !(passingBy && "USER".equals(normalized))) {
                    scoped.add(normalized);
                }
            }
        }

        if (user.getId() != null) {
            MembershipSnapshot snapshot = loadMembershipSnapshot(user.getId());
            for (FlatMembershipSummary fm : snapshot.flats()) {
                if (!"REVOKED".equalsIgnoreCase(fm.appAccessStatus())
                        && targetCommunityId.equals(fm.communityId())) {
                    if (fm.residentType() != null && !fm.residentType().isBlank()) {
                        scoped.add(fm.residentType().trim().toUpperCase(Locale.ROOT));
                    }
                    scoped.add("RESIDENT");
                }
            }

            boolean hasProvider = snapshot.providerCommunities().stream()
                    .anyMatch(c -> targetCommunityId.equals(c.id()));
            if (hasProvider) {
                scoped.add("SERVICE_PROVIDER");
                scoped.add("VENDOR");
            }

            boolean hasSeller = snapshot.sellerCommunities().stream()
                    .anyMatch(c -> targetCommunityId.equals(c.id()));
            if (hasSeller) {
                scoped.add("MARKETPLACE_SELLER");
                scoped.add("VENDOR");
            }
        }

        return List.copyOf(scoped);
    }

    /**
     * Returns all communities the user belongs to along with their community-scoped roles
     * (e.g. Community A -> [OWNER, RESIDENT], Community B -> [TENANT, RESIDENT], Community C -> [VENDOR, SERVICE_PROVIDER]).
     */
    @Transactional(readOnly = true)
    public List<CommunityRoleContext> getCommunityContexts(AppUser user) {
        if (user == null) {
            return Collections.emptyList();
        }
        Long defaultCommunityId = resolveDefaultCommunityId(user);
        Map<Long, String> namesById = new LinkedHashMap<>();
        Map<Long, Set<String>> flatsByCommunity = new LinkedHashMap<>();

        if (user.getCommunity() != null && user.getCommunity().getId() != null) {
            namesById.put(user.getCommunity().getId(), user.getCommunity().getName());
        }
        // Listed even without a flat there, so that its admin can switch back.
        Long roleCommunityId = user.roleCommunity();
        if (roleCommunityId != null && !namesById.containsKey(roleCommunityId)) {
            communityRepository.findById(roleCommunityId)
                    .ifPresent(c -> namesById.put(roleCommunityId, c.getName()));
        }
        if (user.getId() != null) {
            MembershipSnapshot snapshot = loadMembershipSnapshot(user.getId());
            for (FlatMembershipSummary fm : snapshot.flats()) {
                if (!"REVOKED".equalsIgnoreCase(fm.appAccessStatus()) && fm.communityId() != null) {
                    namesById.putIfAbsent(fm.communityId(), fm.communityName());
                    if (fm.flatNumber() != null) {
                        flatsByCommunity.computeIfAbsent(fm.communityId(), k -> new LinkedHashSet<>())
                                .add(fm.flatNumber());
                    }
                }
            }
            for (CommunityRef c : snapshot.providerCommunities()) {
                if (c.id() != null) namesById.putIfAbsent(c.id(), c.name());
            }
            for (CommunityRef c : snapshot.sellerCommunities()) {
                if (c.id() != null) namesById.putIfAbsent(c.id(), c.name());
            }
        }

        List<CommunityRoleContext> contexts = new ArrayList<>();
        for (Map.Entry<Long, String> entry : namesById.entrySet()) {
            Long cid = entry.getKey();
            ResidentUnitContext unit = resolveDefaultUnitContext(user, cid);
            contexts.add(new CommunityRoleContext(
                    cid,
                    entry.getValue(),
                    resolveRolesForCommunity(user, cid),
                    List.copyOf(flatsByCommunity.getOrDefault(cid, Set.of())),
                    cid.equals(defaultCommunityId),
                    unit != null ? unit.flatId() : null,
                    unit != null ? unit.towerId() : null,
                    unit != null ? unit.towerBlock() : null
            ));
        }
        return List.copyOf(contexts);
    }

    /** The community's name, or null when there is no such community. */
    @Transactional(readOnly = true)
    public String communityName(Long communityId) {
        return communityId == null ? null : communityRepository.findById(communityId).map(Community::getName).orElse(null);
    }

    /**
     * Checks if the user is authorized for the given community ID.
     * Super admins are authorized across all communities.
     */
    @Transactional(readOnly = true)
    public boolean isUserAuthorizedForCommunity(AppUser user, Long communityId) {
        if (user == null || communityId == null) {
            return false;
        }

        if (user.hasRole(ROLE_SUPER_ADMIN)) {
            return true;
        }

        return getAuthorizedCommunityIds(user).contains(communityId);
    }

    /**
     * Convenience method to check community authorization by user ID.
     */
    @Transactional(readOnly = true)
    public boolean isUserAuthorizedForCommunity(Long userId, Long communityId) {
        if (userId == null || communityId == null) {
            return false;
        }

        return userRepository.findById(userId)
                .map(user -> isUserAuthorizedForCommunity(user, communityId))
                .orElse(false);
    }

    /**
     * Checks if the user has an active membership for the specified flat/property.
     */
    @Transactional(readOnly = true)
    public boolean isUserAuthorizedForProperty(AppUser user, Long flatId) {
        return isUserAuthorizedForProperty(user, null, flatId);
    }

    /**
     * Checks if the user has an active membership for the specified flat/property within
     * {@code communityId} (when {@code communityId} is supplied).
     */
    @Transactional(readOnly = true)
    public boolean isUserAuthorizedForProperty(AppUser user, Long communityId, Long flatId) {
        if (user == null || flatId == null) {
            return false;
        }

        if (user.hasRole(ROLE_SUPER_ADMIN)) {
            return true;
        }

        if (user.getId() == null) {
            return false;
        }

        // Fast path: reuse already-cached membership snapshot without another DB round-trip
        TimedMembershipSnapshot cached = authCacheEnabled ? membershipCache.get(user.getId()) : null;
        if (cached != null && (System.currentTimeMillis() - cached.timestamp()) < LOCAL_MEMBERSHIP_TTL_MS) {
            for (FlatMembershipSummary fm : cached.snapshot().flats()) {
                if (flatId.equals(fm.flatId()) && !"REVOKED".equalsIgnoreCase(fm.appAccessStatus())) {
                    return communityId == null || fm.communityId() == null || communityId.equals(fm.communityId());
                }
            }
            return false;
        }

        var membershipOpt = flatMembershipRepository.findByUserIdAndFlatId(user.getId(), flatId)
                .filter(fm -> !"REVOKED".equalsIgnoreCase(fm.getAppAccessStatus()));
        if (membershipOpt.isEmpty()) {
            return false;
        }
        if (communityId == null) {
            return true;
        }
        var flat = membershipOpt.get().getFlat();
        return flat == null || flat.getCommunity() == null || communityId.equals(flat.getCommunity().getId());
    }

    /**
     * Checks if the user is authorized to scope requests to {@code towerId} inside {@code communityId}.
     */
    @Transactional(readOnly = true)
    public boolean isUserAuthorizedForTower(AppUser user, Long communityId, Long towerId) {
        if (user == null || communityId == null || towerId == null) {
            return false;
        }
        if (user.hasRole(ROLE_SUPER_ADMIN)) {
            return true;
        }
        List<String> scopedRoles = resolveRolesForCommunity(user, communityId);
        if (scopedRoles.contains("ADMIN") || scopedRoles.contains("COMMUNITY_ADMIN")) {
            return true;
        }
        if (user.getId() != null) {
            MembershipSnapshot snapshot = loadMembershipSnapshot(user.getId());
            for (FlatMembershipSummary fm : snapshot.flats()) {
                if (!"REVOKED".equalsIgnoreCase(fm.appAccessStatus())
                        && communityId.equals(fm.communityId())) {
                    Long flatTowerId = computeTowerId(communityId, fm.towerBlock());
                    if (towerId.equals(flatTowerId)) {
                        return true;
                    }
                }
            }
        }
        String profileTower = (user.getTower() != null && !user.getTower().isBlank())
                ? user.getTower()
                : user.getBlock();
        return towerId.equals(computeTowerId(communityId, profileTower));
    }

    /**
     * Resolves the user's active unit context (community, canonical towerId, towerBlock, flatId, flatNumber)
     * for {@code communityId}. Prefers the primary active {@link FlatMembership} in that community, then
     * any active membership matching {@code user.getFlatNo()}, then falls back to profile tower/block.
     */
    @Transactional(readOnly = true)
    public ResidentUnitContext resolveDefaultUnitContext(AppUser user, Long communityId) {
        if (user == null || communityId == null) {
            return null;
        }
        if (user.getId() != null) {
            MembershipSnapshot snapshot = loadMembershipSnapshot(user.getId());
            FlatMembershipSummary primaryMatch = null;
            FlatMembershipSummary flatNoMatch = null;
            FlatMembershipSummary firstActive = null;

            for (FlatMembershipSummary fm : snapshot.flats()) {
                if ("REVOKED".equalsIgnoreCase(fm.appAccessStatus())
                        || !communityId.equals(fm.communityId())) {
                    continue;
                }
                if (firstActive == null) {
                    firstActive = fm;
                }
                if (Boolean.TRUE.equals(fm.isPrimaryResident()) && primaryMatch == null) {
                    primaryMatch = fm;
                }
                if (user.getFlatNo() != null
                        && user.getFlatNo().equalsIgnoreCase(fm.flatNumber())
                        && flatNoMatch == null) {
                    flatNoMatch = fm;
                }
            }

            FlatMembershipSummary chosen = primaryMatch != null ? primaryMatch : (flatNoMatch != null ? flatNoMatch : firstActive);
            if (chosen != null) {
                return new ResidentUnitContext(
                        communityId,
                        computeTowerId(communityId, chosen.towerBlock()),
                        chosen.towerBlock(),
                        chosen.flatId(),
                        chosen.flatNumber(),
                        Boolean.TRUE.equals(chosen.isPrimaryResident())
                );
            }
        }

        Long homeCid = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId.equals(homeCid)) {
            String towerBlock = (user.getTower() != null && !user.getTower().isBlank())
                    ? user.getTower()
                    : user.getBlock();
            Long towerId = computeTowerId(communityId, towerBlock);
            if (towerId != null || (user.getFlatNo() != null && !user.getFlatNo().isBlank())) {
                return new ResidentUnitContext(communityId, towerId, towerBlock, null, user.getFlatNo(), true);
            }
        }
        return null;
    }

    /**
     * Resolves a specific flat's unit context if the user is authorized for it inside {@code communityId}.
     */
    @Transactional(readOnly = true)
    public ResidentUnitContext resolveUnitContextForFlat(AppUser user, Long communityId, Long flatId) {
        if (user == null || communityId == null || flatId == null || user.getId() == null) {
            return null;
        }
        MembershipSnapshot snapshot = loadMembershipSnapshot(user.getId());
        for (FlatMembershipSummary fm : snapshot.flats()) {
            if (flatId.equals(fm.flatId())
                    && !"REVOKED".equalsIgnoreCase(fm.appAccessStatus())
                    && communityId.equals(fm.communityId())) {
                return new ResidentUnitContext(
                        communityId,
                        computeTowerId(communityId, fm.towerBlock()),
                        fm.towerBlock(),
                        fm.flatId(),
                        fm.flatNumber(),
                        Boolean.TRUE.equals(fm.isPrimaryResident())
                );
            }
        }
        return null;
    }

    /**
     * Resolves the primary/default community ID for the user when none is explicitly requested.
     */
    @Transactional(readOnly = true)
    public Long resolveDefaultCommunityId(AppUser user) {
        if (user == null) {
            return null;
        }

        if (user.getCommunity() != null && user.getCommunity().getId() != null) {
            return user.getCommunity().getId();
        }

        if (user.getId() != null) {
            MembershipSnapshot snapshot = loadMembershipSnapshot(user.getId());
            for (FlatMembershipSummary fm : snapshot.flats()) {
                if (Boolean.TRUE.equals(fm.isPrimaryResident())
                        && !"REVOKED".equalsIgnoreCase(fm.appAccessStatus())
                        && fm.communityId() != null) {
                    return fm.communityId();
                }
            }
            for (FlatMembershipSummary fm : snapshot.flats()) {
                if (!"REVOKED".equalsIgnoreCase(fm.appAccessStatus())
                        && fm.communityId() != null) {
                    return fm.communityId();
                }
            }
        }

        return null;
    }

    /**
     * Resolves the organization ID for the given community and user.
     */
    @Transactional(readOnly = true)
    public Long resolveOrganizationId(Long communityId, AppUser user) {
        if (communityId != null) {
            Long orgId = resolveCachedCommunityOrgId(communityId);
            if (orgId != null) {
                return orgId;
            }
        }

        if (user != null && user.getOrganizationId() != null) {
            return user.getOrganizationId();
        }

        return com.manacommunity.api.config.tenant.TenantContext.DEFAULT_ORG_ID;
    }

    private Long resolveCachedCommunityOrgId(Long communityId) {
        if (authCacheEnabled) {
            long now = System.currentTimeMillis();
            TimedOrgId cached = orgIdCache.get(communityId);
            if (cached != null && (now - cached.timestamp()) < ORG_ID_CACHE_TTL_MS) {
                return cached.orgId();
            }
            if (redisTemplate != null) {
                String key = COMMUNITY_ORG_REDIS_PREFIX + communityId;
                try {
                    String raw = redisTemplate.opsForValue().get(key);
                    if (raw != null) {
                        Long orgId = "NULL".equals(raw) ? null : Long.parseLong(raw);
                        orgIdCache.put(communityId, new TimedOrgId(now, orgId));
                        return orgId;
                    }
                } catch (Exception e) {
                    log.debug("Redis read failed for {}: {}", key, e.getMessage());
                }
            }
        }

        Community community = communityRepository.findById(communityId).orElse(null);
        Long orgId = community != null ? community.getOrganizationId() : null;

        if (authCacheEnabled) {
            long now = System.currentTimeMillis();
            orgIdCache.put(communityId, new TimedOrgId(now, orgId));
            if (redisTemplate != null) {
                String key = COMMUNITY_ORG_REDIS_PREFIX + communityId;
                try {
                    redisTemplate.opsForValue().set(
                            key,
                            orgId != null ? String.valueOf(orgId) : "NULL",
                            Duration.ofMillis(ORG_ID_CACHE_TTL_MS));
                } catch (Exception e) {
                    log.debug("Redis write failed for {}: {}", key, e.getMessage());
                }
            }
        }
        return orgId;
    }

    private MembershipSnapshot loadMembershipSnapshot(Long userId) {
        if (authCacheEnabled) {
            long now = System.currentTimeMillis();
            TimedMembershipSnapshot local = membershipCache.get(userId);
            if (local != null && (now - local.timestamp()) < LOCAL_MEMBERSHIP_TTL_MS) {
                return local.snapshot();
            }
            if (redisTemplate != null) {
                String redisKey = MEMBERSHIP_REDIS_PREFIX + userId;
                try {
                    String json = redisTemplate.opsForValue().get(redisKey);
                    if (json != null && !json.isBlank()) {
                        MembershipSnapshot parsed = CACHE_MAPPER.readValue(json, MembershipSnapshot.class);
                        membershipCache.put(userId, new TimedMembershipSnapshot(now, parsed));
                        return parsed;
                    }
                } catch (Exception e) {
                    log.debug("Redis membership read failed for {}: {}", redisKey, e.getMessage());
                }
            }
        }

        List<FlatMembership> memberships = flatMembershipRepository.findByUserId(userId);
        List<FlatMembershipSummary> flatSummaries = new ArrayList<>();
        if (memberships != null) {
            for (FlatMembership fm : memberships) {
                var flat = fm.getFlat();
                var comm = flat != null ? flat.getCommunity() : null;
                flatSummaries.add(new FlatMembershipSummary(
                        flat != null ? flat.getId() : null,
                        comm != null ? comm.getId() : null,
                        comm != null ? comm.getName() : null,
                        flat != null ? flat.getTowerBlock() : null,
                        flat != null ? flat.getFlatNumber() : null,
                        fm.getAppAccessStatus(),
                        fm.getIsPrimaryResident(),
                        fm.getResidentType()
                ));
            }
        }

        List<CommunityRef> providerCommunities = new ArrayList<>();
        if (serviceProviderRepository != null) {
            List<ServiceProvider> providers = serviceProviderRepository.findAllByUserId(userId);
            if (providers != null) {
                for (ServiceProvider sp : providers) {
                    if (sp.getVerificationStatus() != VerificationStatus.REJECTED && sp.getCommunity() != null) {
                        providerCommunities.add(new CommunityRef(sp.getCommunity().getId(), sp.getCommunity().getName()));
                    }
                }
            }
        }

        List<CommunityRef> sellerCommunities = new ArrayList<>();
        if (marketSellerRepository != null) {
            List<MarketSellerProfile> sellers = marketSellerRepository.findByUserIdAndIsActiveTrue(userId);
            if (sellers != null) {
                for (MarketSellerProfile seller : sellers) {
                    if (seller.getCommunity() != null) {
                        sellerCommunities.add(new CommunityRef(seller.getCommunity().getId(), seller.getCommunity().getName()));
                    }
                }
            }
        }

        MembershipSnapshot snapshot = new MembershipSnapshot(
                List.copyOf(flatSummaries),
                List.copyOf(providerCommunities),
                List.copyOf(sellerCommunities)
        );

        if (authCacheEnabled) {
            long now = System.currentTimeMillis();
            membershipCache.put(userId, new TimedMembershipSnapshot(now, snapshot));
            if (redisTemplate != null) {
                String redisKey = MEMBERSHIP_REDIS_PREFIX + userId;
                try {
                    redisTemplate.opsForValue().set(
                            redisKey,
                            CACHE_MAPPER.writeValueAsString(snapshot),
                            Duration.ofMillis(REDIS_MEMBERSHIP_TTL_MS));
                } catch (Exception e) {
                    log.debug("Redis membership write failed for {}: {}", redisKey, e.getMessage());
                }
            }
        }
        return snapshot;
    }
}
