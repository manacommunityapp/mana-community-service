package com.manacommunity.api.socialhub.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.socialcircle.entity.KittyPartyCycle;
import com.manacommunity.api.socialcircle.repository.KittyPartyCycleRepository;
import com.manacommunity.api.socialhub.config.SocialHubFeatureFlags;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.*;
import com.manacommunity.api.socialhub.entity.*;
import com.manacommunity.api.socialhub.repository.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SocialHubCircleService {

    public static final List<String> SUPPORTED_CAPABILITIES = List.of(
            "MEMBERSHIP", "CHAT", "FEED_POLLS", "EVENTS", "EXPENSES",
            "KITTY_LEDGER", "GAMES", "VENDORS", "ANALYTICS"
    );

    private static final Set<String> SUPPORTED_CAPABILITY_SET = Set.copyOf(SUPPORTED_CAPABILITIES);
    private static final Set<String> PRIVACY_TYPES = Set.of("COMMUNITY_PUBLIC", "PRIVATE", "INVITE_ONLY");
    private static final Set<String> SOCIAL_DEFAULT_CAPABILITIES = Set.of("MEMBERSHIP", "CHAT", "EVENTS", "EXPENSES");
    private static final Set<String> KITTY_DEFAULT_CAPABILITIES = Set.of(
            "MEMBERSHIP", "FEED_POLLS", "EVENTS", "EXPENSES", "KITTY_LEDGER", "GAMES", "VENDORS"
    );
    private static final Set<String> ASSIGNABLE_ROLES = Set.of("ADMIN", "TREASURER", "HOST", "MEMBER", "GUEST");
    private static final Set<String> ADMIN_ROLES = Set.of("OWNER", "ADMIN");
    private static final long INVITATION_TTL_DAYS = 7;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final SocialCircleRepository circleRepository;
    private final SocialCircleMemberRepository memberRepository;
    private final SocialCircleCapabilityRepository capabilityRepository;
    private final SocialCircleInvitationRepository invitationRepository;
    private final SocialCircleJoinRequestRepository joinRequestRepository;
    private final SocialCircleLegacyMapRepository legacyMapRepository;
    private final SocialHubAuthorizationService authorizationService;
    private final SocialHubFeatureFlags featureFlags;
    private final AppUserRepository userRepository;
    private final KittyPartyCycleRepository kittyCycleRepository;

    @Autowired(required = false)
    private SocialHubBridgeService bridgeService;

    // ---------------------------------------------------------------------
    // Circles
    // ---------------------------------------------------------------------

    @Transactional
    public CircleResponse createCircle(AppUser creator, CreateCircleRequest request) {
        if (creator == null || creator.getId() == null) {
            throw new SecurityException("Authenticated user is required");
        }
        Long communityId = (creator.getCommunity() != null && creator.getCommunity().getId() != null)
                ? creator.getCommunity().getId()
                : null;
        boolean personalCircle = communityId == null;
        featureFlags.assertWriteAllowed(communityId);
        if (request == null || request.getName() == null || request.getName().isBlank()) {
            throw new IllegalArgumentException("Circle name is required");
        }

        String name = request.getName().trim();
        if (name.length() < 2 || name.length() > 150) {
            throw new IllegalArgumentException("Circle name must be between 2 and 150 characters");
        }
        String category = normalizeCategory(request.getCategoryCode());
        String privacy = normalizePrivacy(request.getPrivacyType(), "PRIVATE");
        boolean approvalRequired = request.getApprovalRequired() == null || request.getApprovalRequired();
        boolean allowExternal = personalCircle || Boolean.TRUE.equals(request.getAllowExternalMembers());
        int maxMembers = request.getMaxMembers() != null
                ? request.getMaxMembers()
                : (category.contains("KITTY") ? 20 : 50);
        validateCircleSettings(maxMembers, request.getMaxExternalMembers(), allowExternal);

        OffsetDateTime now = OffsetDateTime.now();
        SocialCircle circle = SocialCircle.builder()
                .community(personalCircle ? null : creator.getCommunity())
                .name(name)
                .description(trimToNull(request.getDescription()))
                .categoryCode(category)
                .privacyType(privacy)
                .approvalRequired(approvalRequired)
                .maxMembers(maxMembers)
                .allowExternalMembers(allowExternal)
                .maxExternalMembers(request.getMaxExternalMembers())
                .coverImageUrl(trimToNull(request.getCoverImageUrl()))
                .timezone(request.getTimezone() != null && !request.getTimezone().isBlank()
                        ? request.getTimezone().trim() : "Asia/Kolkata")
                .status("ACTIVE")
                .createdBy(creator)
                .createdAt(now)
                .updatedAt(now)
                .version(0L)
                .build();
        SocialCircle saved = circleRepository.save(circle);

        memberRepository.save(SocialCircleMember.builder()
                .circleId(saved.getId())
                .communityId(communityId)
                .user(creator)
                .roleCode("OWNER")
                .status("ACTIVE")
                .isExternal(false)
                .joinedAt(now)
                .approvedByUserId(creator.getId())
                .approvedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .version(0L)
                .build());

        Set<String> enabledCapabilities = resolveInitialCapabilities(request.getEnabledCapabilities(), category);
        List<SocialCircleCapability> capabilityRows = new ArrayList<>();
        for (String code : SUPPORTED_CAPABILITIES) {
            boolean enabled = enabledCapabilities.contains(code);
            capabilityRows.add(SocialCircleCapability.builder()
                    .circleId(saved.getId())
                    .capabilityCode(code)
                    .enabled(enabled)
                    .enabledByUserId(enabled ? creator.getId() : null)
                    .enabledAt(enabled ? now : null)
                    .build());
        }
        capabilityRepository.saveAll(capabilityRows);

        if (bridgeService != null) {
            bridgeService.ensureBridges(saved, creator, enabledCapabilities);
        }

        log.info("Created social circle id={} source=HUB community={} category={} by user={}",
                saved.getId(), communityId, category, creator.getId());
        return buildCircleResponse(saved, creator, "OWNER", 1L, 0L, capabilityRows);
    }

    @Transactional(readOnly = true)
    public Page<CircleResponse> discoverCircles(
            AppUser viewer,
            String categoryCode,
            String privacyType,
            String capabilityCode,
            String search,
            Pageable pageable
    ) {
        String category = categoryCode != null && !categoryCode.isBlank()
                ? categoryCode.trim().toUpperCase(Locale.ROOT) : null;
        String privacy = privacyType != null && !privacyType.isBlank()
                ? normalizePrivacy(privacyType, null) : null;
        String capability = capabilityCode != null && !capabilityCode.isBlank()
                ? normalizeCapability(capabilityCode) : null;
        String searchTerm = search != null && !search.isBlank() ? search.trim() : null;

        if (viewer.getCommunity() == null || viewer.getCommunity().getId() == null) {
            // Standalone users may discover only active open circles that explicitly permit external members
            // and whose host community has Social Hub reads enabled.
            Page<SocialCircle> open = circleRepository.discoverExternalOpen(category, capability, searchTerm, pageable);
            List<CircleResponse> allowed = open.getContent().stream()
                    .filter(c -> featureFlags.isReadEnabled(authorizationService.circleCommunityId(c)))
                    .filter(c -> capability == null
                            || featureFlags.isCapabilityReadEnabled(authorizationService.circleCommunityId(c), capability))
                    .map(circle -> buildResponseForViewer(circle, viewer))
                    .collect(Collectors.toList());
            return new org.springframework.data.domain.PageImpl<>(allowed, pageable, allowed.size());
        }

        Long communityId = authorizationService.requireCommunityId(viewer);
        if (capability != null) {
            featureFlags.assertCapabilityReadAllowed(communityId, capability);
        }

        return circleRepository.discover(communityId, viewer.getId(), category, privacy,
                        capability, searchTerm, pageable)
                .map(circle -> buildResponseForViewer(circle, viewer));
    }

    @Transactional(readOnly = true)
    public Page<CircleResponse> getMyCircles(AppUser viewer, Pageable pageable) {
        if (viewer == null || viewer.getId() == null) {
            throw new SecurityException("Authenticated user is required");
        }
        if (viewer.getCommunity() == null || viewer.getCommunity().getId() == null) {
            Page<SocialCircle> mine = circleRepository.findMyAllCircles(viewer.getId(), pageable);
            List<CircleResponse> allowed = mine.getContent().stream()
                    .filter(c -> featureFlags.isReadEnabled(authorizationService.circleCommunityId(c)))
                    .map(circle -> buildResponseForViewer(circle, viewer))
                    .collect(Collectors.toList());
            return new org.springframework.data.domain.PageImpl<>(allowed, pageable, allowed.size());
        }
        Long communityId = authorizationService.requireCommunityId(viewer);
        return circleRepository.findMyCircles(viewer.getId(), communityId, pageable)
                .map(circle -> buildResponseForViewer(circle, viewer));
    }

    @Transactional(readOnly = true)
    public CircleResponse getCircleDetails(Long circleId, AppUser viewer) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertCanViewCircle(circle, viewer);
        featureFlags.assertReadAllowed(authorizationService.circleCommunityId(circle));
        return buildResponseForViewer(circle, viewer);
    }

    /**
     * Compatibility-facade read: my circles mapped to a single legacy source
     * system (KITTY_CIRCLE or SOCIAL_GROUP). Pagination stays correct because
     * the source filter runs in the query rather than after mapping.
     */
    @Transactional(readOnly = true)
    public Page<CircleResponse> getMyCirclesByLegacySource(AppUser viewer, String sourceSystem, Pageable pageable) {
        Long communityId = authorizationService.requireCommunityId(viewer);
        String source = normalizeLegacySource(sourceSystem);
        return circleRepository.findMyCirclesByLegacySource(viewer.getId(), communityId, source, pageable)
                .map(circle -> buildResponseForViewer(circle, viewer));
    }

    /**
     * Compatibility-facade read: discoverable circles mapped to a single legacy
     * source system. Canonical privacy rules are intentionally enforced.
     */
    @Transactional(readOnly = true)
    public Page<CircleResponse> discoverCirclesByLegacySource(
            AppUser viewer,
            String sourceSystem,
            String categoryCode,
            Pageable pageable
    ) {
        Long communityId = authorizationService.requireCommunityId(viewer);
        String source = normalizeLegacySource(sourceSystem);
        String category = categoryCode != null && !categoryCode.isBlank()
                ? categoryCode.trim().toUpperCase(Locale.ROOT) : null;
        return circleRepository.discoverByLegacySource(source, communityId, viewer.getId(), category, pageable)
                .map(circle -> buildResponseForViewer(circle, viewer));
    }

    /**
     * Compatibility-facade read: resolve a legacy source ID through
     * {@code social_circle_legacy_map} and return the canonical circle details.
     */
    @Transactional(readOnly = true)
    public CircleResponse getCircleDetailsByLegacySource(AppUser viewer, String sourceSystem, Long sourceId) {
        String source = normalizeLegacySource(sourceSystem);
        Long circleId = resolveLegacyCircleId(source, sourceId);
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertCanViewCircle(circle, viewer);
        featureFlags.assertReadAllowed(authorizationService.circleCommunityId(circle));
        return buildResponseForViewer(circle, viewer);
    }

    @Transactional(readOnly = true)
    public Long resolveLegacyCircleId(String sourceSystem, Long sourceId) {
        if (sourceId == null) {
            throw new IllegalArgumentException("Legacy source id is required");
        }
        String source = normalizeLegacySource(sourceSystem);
        return legacyMapRepository.findBySourceSystemAndSourceId(source, sourceId)
                .map(SocialCircleLegacyMap::getCircleId)
                .orElseThrow(() -> new ResourceNotFoundException("Social circle mapping", sourceId));
    }

    @Transactional
    public CircleResponse updateCircle(Long circleId, AppUser actor, UpdateCircleRequest request) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertAdminOrOwner(circleId, actor.getId());
        if ("ARCHIVED".equalsIgnoreCase(circle.getStatus())) {
            throw new IllegalStateException("Archived circles cannot be edited");
        }
        if (request != null) {
            if (request.getName() != null) {
                String name = request.getName().trim();
                if (name.length() < 2 || name.length() > 150) {
                    throw new IllegalArgumentException("Circle name must be between 2 and 150 characters");
                }
                circle.setName(name);
            }
            if (request.getDescription() != null) {
                circle.setDescription(trimToNull(request.getDescription()));
            }
            if (request.getCategoryCode() != null) {
                circle.setCategoryCode(normalizeCategory(request.getCategoryCode()));
            }
            if (request.getPrivacyType() != null) {
                circle.setPrivacyType(normalizePrivacy(request.getPrivacyType(), null));
            }
            if (request.getApprovalRequired() != null) {
                circle.setApprovalRequired(request.getApprovalRequired());
            }
            if (request.getMaxMembers() != null) {
                circle.setMaxMembers(request.getMaxMembers());
            }
            if (request.getAllowExternalMembers() != null) {
                circle.setAllowExternalMembers(request.getAllowExternalMembers());
            }
            if (request.getMaxExternalMembers() != null) {
                circle.setMaxExternalMembers(request.getMaxExternalMembers());
            }
            if (request.getCoverImageUrl() != null) {
                circle.setCoverImageUrl(trimToNull(request.getCoverImageUrl()));
            }
            if (request.getTimezone() != null && !request.getTimezone().isBlank()) {
                circle.setTimezone(request.getTimezone().trim());
            }
        }
        validateCircleSettings(circle.getMaxMembers(), circle.getMaxExternalMembers(),
                Boolean.TRUE.equals(circle.getAllowExternalMembers()));
        if (circle.getMaxMembers() != null) {
            long activeCount = memberRepository.countByCircleIdAndStatus(circleId, "ACTIVE");
            if (activeCount > circle.getMaxMembers()) {
                throw new IllegalStateException("maxMembers cannot be lower than the active member count");
            }
        }
        if (circle.getMaxExternalMembers() != null) {
            long externalCount = memberRepository.countByCircleIdAndStatusAndIsExternalTrue(circleId, "ACTIVE");
            if (externalCount > circle.getMaxExternalMembers()) {
                throw new IllegalStateException("maxExternalMembers cannot be lower than the external member count");
            }
        }
        circle.setUpdatedAt(OffsetDateTime.now());
        SocialCircle saved = circleRepository.save(circle);
        String role = authorizationService.roleIfActive(saved.getId(), actor.getId());
        return buildResponseForViewer(saved, actor, role);
    }

    @Transactional
    public void archiveCircle(Long circleId, AppUser actor) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertOwner(circleId, actor.getId());
        if ("ARCHIVED".equalsIgnoreCase(circle.getStatus())) {
            throw new IllegalStateException("Circle is already archived");
        }
        OffsetDateTime now = OffsetDateTime.now();
        circle.setStatus("ARCHIVED");
        circle.setDeletedAt(now);
        circle.setUpdatedAt(now);
        circleRepository.save(circle);
    }

    // ---------------------------------------------------------------------
    // Capabilities
    // ---------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<CapabilityResponse> getCapabilities(Long circleId, AppUser viewer) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertCanViewCircle(circle, viewer);
        return mapCapabilities(capabilityRepository.findByCircleId(circleId));
    }

    @Transactional
    public List<CapabilityResponse> updateCapabilities(Long circleId, AppUser actor, UpdateCapabilitiesRequest request) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertAdminOrOwner(circleId, actor.getId());
        if (request == null || request.getCapabilities() == null || request.getCapabilities().isEmpty()) {
            throw new IllegalArgumentException("At least one capability must be supplied");
        }
        if (request.getConfig() != null) {
            for (String code : request.getConfig().keySet()) {
                normalizeCapability(code);
            }
        }

        Long communityId = authorizationService.circleCommunityId(circle);
        OffsetDateTime now = OffsetDateTime.now();
        for (Map.Entry<String, Boolean> entry : request.getCapabilities().entrySet()) {
            String code = normalizeCapability(entry.getKey());
            featureFlags.assertCapabilityWriteAllowed(communityId, code);
            boolean enabled = Boolean.TRUE.equals(entry.getValue());
            if ("MEMBERSHIP".equals(code) && !enabled) {
                throw new IllegalArgumentException("MEMBERSHIP capability cannot be disabled");
            }
            SocialCircleCapability capability = capabilityRepository
                    .findByCircleIdAndCapabilityCode(circleId, code)
                    .orElseGet(() -> SocialCircleCapability.builder()
                            .circleId(circleId)
                            .capabilityCode(code)
                            .enabled(false)
                            .build());
            capability.setEnabled(enabled);
            if (enabled) {
                capability.setEnabledByUserId(actor.getId());
                capability.setEnabledAt(now);
            } else {
                capability.setEnabledByUserId(null);
                capability.setEnabledAt(null);
            }
            if (request.getConfig() != null && request.getConfig().containsKey(code)) {
                Map<String, Object> config = request.getConfig().get(code);
                capability.setConfigJson(config != null ? new LinkedHashMap<>(config) : null);
            }
            capabilityRepository.save(capability);
        }
        List<SocialCircleCapability> refreshed = capabilityRepository.findByCircleId(circleId);
        if (bridgeService != null) {
            Set<String> enabledSet = refreshed.stream()
                    .filter(c -> Boolean.TRUE.equals(c.getEnabled()))
                    .map(SocialCircleCapability::getCapabilityCode)
                    .collect(Collectors.toSet());
            bridgeService.ensureBridges(circle, actor, enabledSet);
        }
        return mapCapabilities(refreshed);
    }

    @Transactional
    public CircleResponse provisionModules(Long circleId, AppUser actor) {
        SocialCircle circle = authorizationService.getActiveCircle(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertMember(circleId, actor.getId());
        featureFlags.assertWriteAllowed(authorizationService.circleCommunityId(circle));
        List<SocialCircleCapability> caps = capabilityRepository.findByCircleId(circleId);
        if (bridgeService != null) {
            Set<String> enabledSet = caps.stream()
                    .filter(c -> Boolean.TRUE.equals(c.getEnabled()))
                    .map(SocialCircleCapability::getCapabilityCode)
                    .collect(Collectors.toSet());
            bridgeService.ensureBridges(circle, actor, enabledSet);
        }
        String role = authorizationService.roleIfActive(circleId, actor.getId());
        return buildResponseForViewer(circle, actor, role);
    }

    // ---------------------------------------------------------------------
    // Members
    // ---------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<MemberResponse> getMembers(Long circleId, AppUser viewer) {
        authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertMember(circleId, viewer.getId());
        return memberRepository.findByCircleIdAndStatusOrderByJoinedAtAsc(circleId, "ACTIVE").stream()
                .map(this::mapMember)
                .collect(Collectors.toList());
    }

    @Transactional
    public MemberResponse updateMember(Long circleId, Long targetUserId, AppUser actor, UpdateMemberRequest request) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        SocialCircleMember actorMember = authorizationService.getActiveMember(circleId, actor.getId());
        if (!ADMIN_ROLES.contains(actorMember.getRoleCode())) {
            throw new SecurityException("Requires circle Admin or Owner role");
        }
        if (request == null || (request.getRoleCode() == null && request.getStatus() == null)) {
            throw new IllegalArgumentException("roleCode or status is required");
        }
        SocialCircleMember target = memberRepository.findByCircleIdAndUser_Id(circleId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Circle Member", targetUserId));
        if ("OWNER".equals(target.getRoleCode())) {
            throw new SecurityException("Owner role can only be changed through ownership transfer");
        }
        if ("ADMIN".equals(actorMember.getRoleCode()) && "ADMIN".equals(target.getRoleCode())) {
            throw new SecurityException("Only the circle owner can modify another admin");
        }

        if (request.getRoleCode() != null) {
            String role = request.getRoleCode().trim().toUpperCase(Locale.ROOT);
            if (!ASSIGNABLE_ROLES.contains(role)) {
                throw new IllegalArgumentException("Invalid member role: " + role);
            }
            target.setRoleCode(role);
        }
        if (request.getStatus() != null) {
            String status = request.getStatus().trim().toUpperCase(Locale.ROOT);
            if (!Set.of("ACTIVE", "SUSPENDED").contains(status)) {
                throw new IllegalArgumentException("Invalid member status: " + status);
            }
            target.setStatus(status);
            if ("ACTIVE".equals(status) && target.getJoinedAt() == null) {
                target.setJoinedAt(OffsetDateTime.now());
            }
        }
        target.setUpdatedAt(OffsetDateTime.now());
        MemberResponse saved = mapMember(memberRepository.save(target));
        if (bridgeService != null) {
            bridgeService.syncMembers(circle);
        }
        return saved;
    }

    @Transactional
    public void removeMember(Long circleId, Long targetUserId, AppUser actor) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        SocialCircleMember actorMember = authorizationService.getActiveMember(circleId, actor.getId());
        if (!ADMIN_ROLES.contains(actorMember.getRoleCode())) {
            throw new SecurityException("Requires circle Admin or Owner role");
        }
        if (Objects.equals(actor.getId(), targetUserId)) {
            throw new IllegalArgumentException("Use the leave endpoint to leave the circle");
        }
        SocialCircleMember target = memberRepository.findByCircleIdAndUser_Id(circleId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Circle Member", targetUserId));
        if ("OWNER".equals(target.getRoleCode())) {
            throw new SecurityException("The circle owner cannot be removed");
        }
        if ("ADMIN".equals(actorMember.getRoleCode()) && "ADMIN".equals(target.getRoleCode())) {
            throw new SecurityException("Only the circle owner can remove another admin");
        }
        target.setStatus("REMOVED");
        target.setUpdatedAt(OffsetDateTime.now());
        memberRepository.save(target);
        if (bridgeService != null) {
            bridgeService.syncMembers(circle);
        }
    }

    @Transactional
    public void leaveCircle(Long circleId, AppUser actor) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        SocialCircleMember member = authorizationService.getActiveMember(circleId, actor.getId());
        OffsetDateTime now = OffsetDateTime.now();
        if ("OWNER".equals(member.getRoleCode())) {
            long activeCount = memberRepository.countByCircleIdAndStatus(circleId, "ACTIVE");
            if (activeCount > 1) {
                throw new SecurityException("Transfer ownership before leaving the circle");
            }
            member.setStatus("LEFT");
            member.setUpdatedAt(now);
            memberRepository.save(member);
            circle.setStatus("ARCHIVED");
            circle.setDeletedAt(now);
            circle.setUpdatedAt(now);
            circleRepository.save(circle);
            return;
        }
        member.setStatus("LEFT");
        member.setUpdatedAt(now);
        memberRepository.save(member);
        if (bridgeService != null) {
            bridgeService.syncMembers(circle);
        }
    }

    @Transactional
    public void transferOwnership(Long circleId, AppUser actor, TransferOwnershipRequest request) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertOwner(circleId, actor.getId());
        if (request == null || request.getUserId() == null) {
            throw new IllegalArgumentException("Target userId is required");
        }
        if (Objects.equals(request.getUserId(), actor.getId())) {
            throw new IllegalArgumentException("Cannot transfer ownership to yourself");
        }
        SocialCircleMember target = memberRepository.findByCircleIdAndUser_Id(circleId, request.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Circle Member", request.getUserId()));
        if (!"ACTIVE".equalsIgnoreCase(target.getStatus())) {
            throw new IllegalStateException("Ownership can only be transferred to an active member");
        }
        if (Boolean.TRUE.equals(target.getIsExternal())) {
            throw new SecurityException("External members cannot own a circle");
        }
        SocialCircleMember owner = authorizationService.getActiveMember(circleId, actor.getId());
        OffsetDateTime now = OffsetDateTime.now();
        target.setRoleCode("OWNER");
        target.setUpdatedAt(now);
        owner.setRoleCode("ADMIN");
        owner.setUpdatedAt(now);
        memberRepository.save(target);
        memberRepository.save(owner);
        if (bridgeService != null) {
            bridgeService.syncMembers(circle);
        }
    }

    // ---------------------------------------------------------------------
    // Join requests and invitations
    // ---------------------------------------------------------------------

    @Transactional
    public JoinRequestResponse requestToJoin(Long circleId, AppUser actor, JoinRequestCreateRequest request) {
        SocialCircle circle = authorizationService.getActiveCircle(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        if (authorizationService.isActiveMember(circleId, actor.getId())) {
            throw new IllegalStateException("Already an active member of this circle");
        }
        if ("INVITE_ONLY".equalsIgnoreCase(circle.getPrivacyType())) {
            throw new SecurityException("This circle is invite-only");
        }
        boolean effectiveApproval = "PRIVATE".equalsIgnoreCase(circle.getPrivacyType())
                || Boolean.TRUE.equals(circle.getApprovalRequired());
        OffsetDateTime now = OffsetDateTime.now();
        if (!effectiveApproval) {
            enforceMemberCapacity(circle, null);
            SocialCircleMember member = memberRepository.findByCircleIdAndUser_Id(circleId, actor.getId())
                    .orElseGet(() -> SocialCircleMember.builder()
                            .circleId(circleId)
                            .communityId(authorizationService.circleCommunityId(circle))
                            .user(actor)
                            .createdAt(now)
                            .build());
            member.setRoleCode("MEMBER");
            member.setStatus("ACTIVE");
            member.setIsExternal(false);
            member.setJoinedAt(member.getJoinedAt() != null ? member.getJoinedAt() : now);
            member.setApprovedByUserId(actor.getId());
            member.setApprovedAt(now);
            member.setUpdatedAt(now);
            memberRepository.save(member);
            if (bridgeService != null) {
                bridgeService.syncMembers(circle);
            }
            return JoinRequestResponse.builder()
                    .circleId(circleId)
                    .userId(actor.getId())
                    .fullName(actor.getFullName())
                    .message(request != null ? trimToNull(request.getMessage()) : null)
                    .status("ACTIVE")
                    .createdAt(now)
                    .build();
        }

        SocialCircleJoinRequest joinRequest = joinRequestRepository
                .findByCircleIdAndUserIdAndStatus(circleId, actor.getId(), "PENDING")
                .orElseGet(() -> SocialCircleJoinRequest.builder()
                        .circleId(circleId)
                        .communityId(authorizationService.circleCommunityId(circle))
                        .userId(actor.getId())
                        .status("PENDING")
                        .createdAt(now)
                        .version(0L)
                        .build());
        joinRequest.setMessage(request != null ? trimToNull(request.getMessage()) : null);
        SocialCircleJoinRequest saved = joinRequestRepository.save(joinRequest);
        return mapJoinRequest(saved, actor.getFullName());
    }

    @Transactional(readOnly = true)
    public List<JoinRequestResponse> getJoinRequests(Long circleId, AppUser actor) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertAdminOrOwner(circleId, actor.getId());
        return joinRequestRepository.findByCircleIdAndStatusOrderByCreatedAtAsc(circleId, "PENDING").stream()
                .map(jr -> mapJoinRequest(jr, resolveUserName(jr.getUserId())))
                .collect(Collectors.toList());
    }

    @Transactional
    public JoinRequestResponse approveJoinRequest(Long circleId, Long requestId, AppUser actor) {
        SocialCircle circle = authorizationService.getActiveCircle(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertAdminOrOwner(circleId, actor.getId());
        SocialCircleJoinRequest request = joinRequestRepository.findByIdAndCircleId(requestId, circleId)
                .orElseThrow(() -> new ResourceNotFoundException("Join Request", requestId));
        if (!"PENDING".equalsIgnoreCase(request.getStatus())) {
            throw new IllegalStateException("Join request is not pending");
        }
        AppUser applicant = userRepository.findById(request.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User", request.getUserId()));
        Long circleCommunityId = authorizationService.circleCommunityId(circle);
        boolean external = circleCommunityId != null
                && (applicant.getCommunity() == null
                    || !Objects.equals(applicant.getCommunity().getId(), circleCommunityId));
        if (external) {
            if (!Boolean.TRUE.equals(circle.getAllowExternalMembers())) {
                throw new SecurityException("This circle does not allow external members");
            }
            long externalCount = memberRepository.countByCircleIdAndStatusAndIsExternalTrue(circleId, "ACTIVE");
            if (circle.getMaxExternalMembers() != null && externalCount >= circle.getMaxExternalMembers()) {
                throw new IllegalStateException("Maximum external members reached for this circle");
            }
        }
        enforceMemberCapacity(circle, request.getUserId());
        OffsetDateTime now = OffsetDateTime.now();
        SocialCircleMember member = memberRepository.findByCircleIdAndUser_Id(circleId, applicant.getId())
                .orElseGet(() -> SocialCircleMember.builder()
                        .circleId(circleId)
                        .communityId(circleCommunityId)
                        .user(applicant)
                        .createdAt(now)
                        .build());
        member.setRoleCode("MEMBER");
        member.setStatus("ACTIVE");
        member.setIsExternal(external);
        member.setJoinedAt(member.getJoinedAt() != null ? member.getJoinedAt() : now);
        member.setApprovedByUserId(actor.getId());
        member.setApprovedAt(now);
        member.setUpdatedAt(now);
        memberRepository.save(member);
        if (bridgeService != null) {
            bridgeService.syncMembers(circle);
        }
        request.setStatus("APPROVED");
        request.setReviewedByUserId(actor.getId());
        request.setReviewedAt(now);
        SocialCircleJoinRequest saved = joinRequestRepository.save(request);
        return mapJoinRequest(saved, applicant.getFullName());
    }

    @Transactional
    public JoinRequestResponse rejectJoinRequest(Long circleId, Long requestId, AppUser actor) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertAdminOrOwner(circleId, actor.getId());
        SocialCircleJoinRequest request = joinRequestRepository.findByIdAndCircleId(requestId, circleId)
                .orElseThrow(() -> new ResourceNotFoundException("Join Request", requestId));
        if (!"PENDING".equalsIgnoreCase(request.getStatus())) {
            throw new IllegalStateException("Join request is not pending");
        }
        request.setStatus("REJECTED");
        request.setReviewedByUserId(actor.getId());
        request.setReviewedAt(OffsetDateTime.now());
        SocialCircleJoinRequest saved = joinRequestRepository.save(request);
        return mapJoinRequest(saved, resolveUserName(saved.getUserId()));
    }

    @Transactional
    public InvitationCreatedResponse inviteMember(Long circleId, AppUser actor, InvitationCreateRequest request) {
        SocialCircle circle = authorizationService.getActiveCircle(circleId);
        authorizationService.assertSameCommunity(circle, actor);
        authorizationService.assertAdminOrOwner(circleId, actor.getId());
        if (request == null) {
            throw new IllegalArgumentException("Invitation target is required");
        }
        String email = trimToNull(request.getInvitedEmail());
        String phone = trimToNull(request.getInvitedPhone());
        final Long requestedUserId = request.getInvitedUserId();
        Long invitedUserId = requestedUserId;
        if (invitedUserId == null && email == null && phone == null) {
            throw new IllegalArgumentException("invitedUserId, invitedPhone, or invitedEmail is required");
        }

        AppUser invitedUser = null;
        if (requestedUserId != null) {
            invitedUser = userRepository.findById(requestedUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("User", requestedUserId));
        } else if (phone != null) {
            invitedUser = userRepository.findByPhone(phone).orElse(null);
        } else if (email != null) {
            invitedUser = userRepository.findByEmailIgnoreCase(email).orElse(null);
        }

        Long inviteCircleCommunityId = authorizationService.circleCommunityId(circle);
        boolean externalInvite = inviteCircleCommunityId != null
                && invitedUser != null
                && invitedUser.getCommunity() != null
                && !Objects.equals(invitedUser.getCommunity().getId(), inviteCircleCommunityId);
        if (externalInvite) {
            if (!Boolean.TRUE.equals(circle.getAllowExternalMembers())) {
                throw new IllegalStateException("This circle does not allow external members");
            }
            long externalCount = memberRepository.countByCircleIdAndStatusAndIsExternalTrue(circleId, "ACTIVE");
            if (circle.getMaxExternalMembers() != null && externalCount >= circle.getMaxExternalMembers()) {
                throw new IllegalStateException("Maximum external members reached for this circle");
            }
        }

        if (invitedUser != null) {
            if (memberRepository.existsByCircleIdAndUser_IdAndStatus(circleId, invitedUser.getId(), "ACTIVE")) {
                throw new IllegalStateException("User is already an active member of this circle");
            }
            if (invitedUserId == null) invitedUserId = invitedUser.getId();
        }
        enforceMemberCapacity(circle, invitedUserId);

        final Long boundUserId = invitedUserId;
        boolean duplicatePending = invitationRepository.findByCircleIdAndStatus(circleId, "PENDING").stream()
                .anyMatch(inv -> (boundUserId != null && Objects.equals(inv.getInvitedUserId(), boundUserId))
                        || (phone != null && Objects.equals(inv.getInvitedPhone(), phone))
                        || (email != null && inv.getInvitedEmail() != null
                            && inv.getInvitedEmail().equalsIgnoreCase(email)));
        if (duplicatePending) {
            throw new IllegalStateException("A pending invitation already exists for this invitee");
        }

        String rawToken = generateInviteToken();
        OffsetDateTime now = OffsetDateTime.now();
        SocialCircleInvitation invitation = SocialCircleInvitation.builder()
                .circleId(circleId)
                .communityId(authorizationService.circleCommunityId(circle))
                .invitedUserId(invitedUserId)
                .invitedEmail(email)
                .invitedPhone(phone != null ? phone : (invitedUser != null ? trimToNull(invitedUser.getPhone()) : null))
                .invitedByUserId(actor.getId())
                .tokenHash(hashToken(rawToken))
                .status("PENDING")
                .expiresAt(now.plusDays(INVITATION_TTL_DAYS))
                .createdAt(now)
                .version(0L)
                .build();
        SocialCircleInvitation saved = invitationRepository.save(invitation);
        log.info("Social circle {} invitation id={} created by user={}", circleId, saved.getId(), actor.getId());
        return InvitationCreatedResponse.builder()
                .invitation(mapInvitation(saved, circle.getName()))
                .inviteToken(rawToken)
                .build();
    }

    @Transactional
    public InvitationResponse acceptInvitation(String token, AppUser actor) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Invitation token is required");
        }
        SocialCircleInvitation invitation = invitationRepository.findByTokenHash(hashToken(token.trim()))
                .orElseThrow(() -> new IllegalArgumentException("Invalid invitation token"));
        OffsetDateTime now = OffsetDateTime.now();
        if (!"PENDING".equalsIgnoreCase(invitation.getStatus())) {
            throw new IllegalStateException("Invitation is no longer pending");
        }
        if (invitation.getExpiresAt() == null || invitation.getExpiresAt().isBefore(now)) {
            invitation.setStatus("EXPIRED");
            invitationRepository.save(invitation);
            throw new IllegalStateException("Invitation has expired");
        }
        if (invitation.getInvitedUserId() != null) {
            if (!Objects.equals(invitation.getInvitedUserId(), actor.getId())) {
                throw new SecurityException("Invitation is bound to a different user");
            }
        } else if (invitation.getInvitedPhone() != null && !invitation.getInvitedPhone().isBlank()) {
            if (actor.getPhone() == null
                    || !invitation.getInvitedPhone().trim().equals(actor.getPhone().trim())) {
                throw new SecurityException("Invitation phone does not match the authenticated user");
            }
        } else if (invitation.getInvitedEmail() != null && !invitation.getInvitedEmail().isBlank()) {
            if (actor.getEmail() == null || !invitation.getInvitedEmail().trim().equalsIgnoreCase(actor.getEmail().trim())) {
                throw new SecurityException("Invitation email does not match the authenticated user");
            }
        } else {
            throw new SecurityException("Invitation is not bound to an invitee");
        }

        SocialCircle circle = authorizationService.getCircleOrThrow(invitation.getCircleId());
        if (!"ACTIVE".equalsIgnoreCase(circle.getStatus())) {
            throw new IllegalStateException("Circle is not active");
        }
        Long circleCommunityId = authorizationService.circleCommunityId(circle);
        featureFlags.assertWriteAllowed(circleCommunityId);
        Long actorCommunityId = actor.getCommunity() != null ? actor.getCommunity().getId() : null;
        boolean external = circleCommunityId != null
                && (actorCommunityId == null || !Objects.equals(actorCommunityId, circleCommunityId));
        if (external) {
            if (!Boolean.TRUE.equals(circle.getAllowExternalMembers())) {
                throw new SecurityException("This circle does not allow external members");
            }
            long externalCount = memberRepository.countByCircleIdAndStatusAndIsExternalTrue(circle.getId(), "ACTIVE");
            if (circle.getMaxExternalMembers() != null && externalCount >= circle.getMaxExternalMembers()) {
                throw new IllegalStateException("Maximum external members reached for this circle");
            }
        }
        if (!authorizationService.isActiveMember(circle.getId(), actor.getId())) {
            enforceMemberCapacity(circle, actor.getId());
        }

        SocialCircleMember member = memberRepository.findByCircleIdAndUser_Id(circle.getId(), actor.getId())
                .orElseGet(() -> SocialCircleMember.builder()
                        .circleId(circle.getId())
                        .communityId(circleCommunityId)
                        .user(actor)
                        .createdAt(now)
                        .build());
        member.setRoleCode("MEMBER");
        member.setStatus("ACTIVE");
        member.setIsExternal(external);
        member.setJoinedAt(member.getJoinedAt() != null ? member.getJoinedAt() : now);
        member.setApprovedByUserId(invitation.getInvitedByUserId());
        member.setApprovedAt(now);
        member.setUpdatedAt(now);
        memberRepository.save(member);
        if (bridgeService != null) {
            bridgeService.syncMembers(circle);
        }

        invitation.setStatus("ACCEPTED");
        invitation.setAcceptedAt(now);
        SocialCircleInvitation saved = invitationRepository.save(invitation);
        return mapInvitation(saved, circle.getName());
    }

    @Transactional(readOnly = true)
    public List<InvitationResponse> listMyInvitations(AppUser actor) {
        Map<Long, SocialCircleInvitation> byId = new LinkedHashMap<>();
        for (SocialCircleInvitation inv : invitationRepository.findByInvitedUserIdAndStatus(actor.getId(), "PENDING")) {
            byId.put(inv.getId(), inv);
        }
        if (actor.getPhone() != null && !actor.getPhone().isBlank()) {
            for (SocialCircleInvitation inv : invitationRepository.findByInvitedPhoneAndStatus(actor.getPhone().trim(), "PENDING")) {
                byId.putIfAbsent(inv.getId(), inv);
            }
        }
        if (actor.getEmail() != null && !actor.getEmail().isBlank()) {
            for (SocialCircleInvitation inv : invitationRepository.findByInvitedEmailIgnoreCaseAndStatus(actor.getEmail().trim(), "PENDING")) {
                byId.putIfAbsent(inv.getId(), inv);
            }
        }
        OffsetDateTime now = OffsetDateTime.now();
        return byId.values().stream()
                .filter(inv -> inv.getExpiresAt() == null || !inv.getExpiresAt().isBefore(now))
                .filter(inv -> circleRepository.findById(inv.getCircleId())
                        .filter(c -> c.getDeletedAt() == null)
                        .map(c -> featureFlags.isReadEnabled(authorizationService.circleCommunityId(c)))
                        .orElse(false))
                .sorted(Comparator.comparing(SocialCircleInvitation::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(inv -> mapInvitation(inv, resolveCircleName(inv.getCircleId())))
                .collect(Collectors.toList());
    }

    // ---------------------------------------------------------------------
    // Dashboard / analytics
    // ---------------------------------------------------------------------

    /**
     * Returns rollout flags and safe capability lists so clients can decide
     * whether to render the canonical hub or fall back to legacy screens.
     * This endpoint is intentionally readable even while canonical reads are
     * disabled, because it only exposes flags/config, never circle data.
     */
    @Transactional(readOnly = true)
    public HubBootstrapResponse getHubBootstrap(AppUser viewer) {
        Long communityId = authorizationService.requireCommunityId(viewer);
        boolean enabled = featureFlags.isCommunityEnabled(communityId);
        boolean readEnabled = featureFlags.isReadEnabled(communityId);
        boolean writeEnabled = featureFlags.isWriteEnabled(communityId);
        List<String> readable = SUPPORTED_CAPABILITIES.stream()
                .filter(code -> featureFlags.isCapabilityReadEnabled(communityId, code))
                .collect(Collectors.toList());
        List<String> writable = SUPPORTED_CAPABILITIES.stream()
                .filter(code -> featureFlags.isCapabilityWriteEnabled(communityId, code))
                .collect(Collectors.toList());
        return HubBootstrapResponse.builder()
                .communityId(communityId)
                .enabled(enabled)
                .readEnabled(readEnabled)
                .writeEnabled(writeEnabled)
                .canonicalBasePath("/api/v1/social")
                .supportedCapabilities(SUPPORTED_CAPABILITIES)
                .readableCapabilities(readable)
                .writableCapabilities(writable)
                .legacyFallbackAvailable(true)
                .generatedAt(OffsetDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public DashboardResponse getDashboard(AppUser actor) {
        Long communityId = authorizationService.requireCommunityId(actor);
        long myCircles = circleRepository.countMyCircles(actor.getId(), communityId);
        long discoverable = circleRepository.countDiscoverable(communityId, actor.getId());
        long pendingInvitations = listMyInvitations(actor).size();

        List<Long> adminCircleIds = memberRepository
                .findByUser_IdAndStatusAndRoleCodeIn(actor.getId(), "ACTIVE", ADMIN_ROLES)
                .stream()
                .map(SocialCircleMember::getCircleId)
                .distinct()
                .collect(Collectors.toList());
        long pendingJoinRequests = adminCircleIds.isEmpty() ? 0L
                : joinRequestRepository.countByCircleIdInAndStatus(adminCircleIds, "PENDING");

        long activeKittyCycles = countActiveKittyCyclesForUser(actor.getId(), communityId);
        return DashboardResponse.builder()
                .communityId(communityId)
                .totalMyCircles(myCircles)
                .discoverableCircles(discoverable)
                .pendingInvitations(pendingInvitations)
                .pendingJoinRequestsForMyCircles(pendingJoinRequests)
                .activeKittyCycles(activeKittyCycles)
                .generatedAt(OffsetDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public CircleAnalyticsResponse getCircleAnalytics(Long circleId, AppUser actor) {
        SocialCircle circle = authorizationService.getCircleOrThrow(circleId);
        authorizationService.assertMember(circleId, actor.getId());
        Long communityId = authorizationService.circleCommunityId(circle);
        featureFlags.assertCapabilityReadAllowed(communityId, "ANALYTICS");
        authorizationService.assertCapabilityEnabled(circleId, "ANALYTICS");
        List<SocialCircleMember> activeMembers =
                memberRepository.findByCircleIdAndStatusOrderByJoinedAtAsc(circleId, "ACTIVE");
        Map<String, Long> roleCounts = new LinkedHashMap<>();
        for (String role : List.of("OWNER", "ADMIN", "TREASURER", "HOST", "MEMBER", "GUEST")) {
            roleCounts.put(role, 0L);
        }
        activeMembers.forEach(m -> roleCounts.merge(m.getRoleCode(), 1L, Long::sum));
        List<CapabilityResponse> capabilities = mapCapabilities(capabilityRepository.findByCircleId(circleId));
        List<String> enabled = capabilities.stream()
                .filter(c -> Boolean.TRUE.equals(c.getEnabled()))
                .map(CapabilityResponse::getCapabilityCode)
                .collect(Collectors.toList());
        long activeCycles = enabled.contains("KITTY_LEDGER")
                ? countActiveKittyCyclesForCircles(List.of(circleId)) : 0L;
        long externalCount = activeMembers.stream().filter(m -> Boolean.TRUE.equals(m.getIsExternal())).count();
        return CircleAnalyticsResponse.builder()
                .circleId(circleId)
                .activeMemberCount((long) activeMembers.size())
                .externalMemberCount(externalCount)
                .activeRoleCounts(roleCounts)
                .enabledCapabilities(enabled)
                .activeKittyCycles(activeCycles)
                .generatedAt(OffsetDateTime.now())
                .build();
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private CircleResponse buildResponseForViewer(SocialCircle circle, AppUser viewer) {
        return buildResponseForViewer(circle, viewer, authorizationService.roleIfActive(circle.getId(), viewer.getId()));
    }

    private CircleResponse buildResponseForViewer(SocialCircle circle, AppUser viewer, String role) {
        Long circleId = circle.getId();
        Long activeCount = memberRepository.countByCircleIdAndStatus(circleId, "ACTIVE");
        Long externalCount = memberRepository.countByCircleIdAndStatusAndIsExternalTrue(circleId, "ACTIVE");
        List<CapabilityResponse> caps = mapCapabilities(capabilityRepository.findByCircleId(circleId));
        boolean member = role != null;
        boolean canViewMembers = member;
        return buildCircleResponse(circle, viewer, role, activeCount, externalCount, caps, member, canViewMembers);
    }

    private CircleResponse buildCircleResponse(
            SocialCircle circle,
            AppUser viewer,
            String role,
            Long activeCount,
            Long externalCount,
            List<SocialCircleCapability> capabilityRows
    ) {
        List<CapabilityResponse> caps = mapCapabilities(capabilityRows);
        boolean member = role != null && !"NONE".equals(role);
        return buildCircleResponse(circle, viewer, role, activeCount, externalCount, caps, member, member);
    }

    private CircleResponse buildCircleResponse(
            SocialCircle circle,
            AppUser viewer,
            String role,
            Long activeCount,
            Long externalCount,
            List<CapabilityResponse> caps,
            boolean isMember,
            boolean canViewMembers
    ) {
        Long createdById = circle.getCreatedBy() != null ? circle.getCreatedBy().getId() : null;
        String createdByName = circle.getCreatedBy() != null ? circle.getCreatedBy().getFullName() : null;
        List<SocialCircleLegacyMap> legacyMaps = legacyMapRepository.findByCircleId(circle.getId());
        String legacySourceSystem = null;
        Long legacySourceId = null;
        Long legacyKittyCircleId = null;
        Long legacySocialGroupId = null;
        if (legacyMaps != null && !legacyMaps.isEmpty()) {
            legacyKittyCircleId = legacyMaps.stream()
                    .filter(m -> "KITTY_CIRCLE".equalsIgnoreCase(m.getSourceSystem()))
                    .map(SocialCircleLegacyMap::getSourceId)
                    .findFirst()
                    .orElse(null);
            legacySocialGroupId = legacyMaps.stream()
                    .filter(m -> "SOCIAL_GROUP".equalsIgnoreCase(m.getSourceSystem()))
                    .map(SocialCircleLegacyMap::getSourceId)
                    .findFirst()
                    .orElse(null);
            boolean kittyCategory = circle.getCategoryCode() != null
                    && circle.getCategoryCode().toUpperCase(Locale.ROOT).contains("KITTY");
            SocialCircleLegacyMap preferred = legacyMaps.stream()
                    .filter(m -> kittyCategory
                            ? "KITTY_CIRCLE".equalsIgnoreCase(m.getSourceSystem())
                            : "SOCIAL_GROUP".equalsIgnoreCase(m.getSourceSystem()))
                    .findFirst()
                    .orElse(legacyMaps.get(0));
            legacySourceSystem = preferred.getSourceSystem();
            legacySourceId = preferred.getSourceId();
        }
        return CircleResponse.builder()
                .id(circle.getId())
                .communityId(authorizationService.circleCommunityId(circle))
                .name(circle.getName())
                .description(circle.getDescription())
                .categoryCode(circle.getCategoryCode())
                .privacyType(circle.getPrivacyType())
                .approvalRequired(circle.getApprovalRequired())
                .maxMembers(circle.getMaxMembers())
                .allowExternalMembers(circle.getAllowExternalMembers())
                .maxExternalMembers(circle.getMaxExternalMembers())
                .coverImageUrl(circle.getCoverImageUrl())
                .timezone(circle.getTimezone())
                .status(circle.getStatus())
                .createdById(createdById)
                .createdByName(createdByName)
                .createdAt(circle.getCreatedAt())
                .updatedAt(circle.getUpdatedAt())
                .currentUserRole(role)
                .isMember(isMember)
                .currentMembersCount(activeCount)
                .externalMembersCount(externalCount)
                .capabilities(caps)
                .legacySourceSystem(legacySourceSystem)
                .legacySourceId(legacySourceId)
                .legacyKittyCircleId(legacyKittyCircleId)
                .legacySocialGroupId(legacySocialGroupId)
                .build();
    }

    private List<CapabilityResponse> mapCapabilities(List<SocialCircleCapability> rows) {
        Map<String, SocialCircleCapability> byCode = new HashMap<>();
        if (rows != null) {
            rows.forEach(r -> byCode.put(r.getCapabilityCode(), r));
        }
        List<CapabilityResponse> result = new ArrayList<>();
        for (String code : SUPPORTED_CAPABILITIES) {
            SocialCircleCapability row = byCode.get(code);
            if (row == null) {
                continue;
            }
            result.add(CapabilityResponse.builder()
                    .capabilityCode(row.getCapabilityCode())
                    .enabled(Boolean.TRUE.equals(row.getEnabled()))
                    .config(row.getConfigJson())
                    .enabledAt(row.getEnabledAt())
                    .build());
        }
        return result;
    }

    private MemberResponse mapMember(SocialCircleMember member) {
        AppUser user = member.getUser();
        return MemberResponse.builder()
                .memberId(member.getId())
                .userId(user != null ? user.getId() : null)
                .fullName(user != null ? user.getFullName() : null)
                .roleCode(member.getRoleCode())
                .status(member.getStatus())
                .isExternal(Boolean.TRUE.equals(member.getIsExternal()))
                .externalSocietyName(member.getExternalSocietyName())
                .joinedAt(member.getJoinedAt())
                .build();
    }

    private JoinRequestResponse mapJoinRequest(SocialCircleJoinRequest jr, String fullName) {
        return JoinRequestResponse.builder()
                .id(jr.getId())
                .circleId(jr.getCircleId())
                .userId(jr.getUserId())
                .fullName(fullName)
                .message(jr.getMessage())
                .status(jr.getStatus())
                .reviewedByUserId(jr.getReviewedByUserId())
                .reviewedAt(jr.getReviewedAt())
                .createdAt(jr.getCreatedAt())
                .build();
    }

    private InvitationResponse mapInvitation(SocialCircleInvitation inv, String circleName) {
        return InvitationResponse.builder()
                .id(inv.getId())
                .circleId(inv.getCircleId())
                .circleName(circleName)
                .invitedUserId(inv.getInvitedUserId())
                .invitedEmail(inv.getInvitedEmail())
                .invitedPhone(inv.getInvitedPhone())
                .invitedByUserId(inv.getInvitedByUserId())
                .status(inv.getStatus())
                .expiresAt(inv.getExpiresAt())
                .acceptedAt(inv.getAcceptedAt())
                .createdAt(inv.getCreatedAt())
                .build();
    }

    private String resolveUserName(Long userId) {
        if (userId == null) return null;
        return userRepository.findById(userId).map(AppUser::getFullName).orElse(null);
    }

    private String resolveCircleName(Long circleId) {
        if (circleId == null) return null;
        return circleRepository.findById(circleId).map(SocialCircle::getName).orElse(null);
    }

    private void enforceMemberCapacity(SocialCircle circle, Long excludingUserId) {
        if (circle.getMaxMembers() == null) {
            return;
        }
        long activeCount = memberRepository.countByCircleIdAndStatus(circle.getId(), "ACTIVE");
        if (excludingUserId != null
                && memberRepository.existsByCircleIdAndUser_IdAndStatus(circle.getId(), excludingUserId, "ACTIVE")) {
            return;
        }
        if (activeCount >= circle.getMaxMembers()) {
            throw new IllegalStateException("Circle has reached maximum member capacity");
        }
    }

    private long countActiveKittyCyclesForUser(Long userId, Long communityId) {
        List<Long> memberCircleIds = memberRepository.findByUser_IdAndStatus(userId, "ACTIVE").stream()
                .map(SocialCircleMember::getCircleId)
                .distinct()
                .collect(Collectors.toList());
        if (memberCircleIds.isEmpty()) {
            return 0L;
        }
        List<Long> communityCircleIds = circleRepository.findByIdInAndDeletedAtIsNull(memberCircleIds).stream()
                .filter(c -> c.getCommunity() != null && Objects.equals(c.getCommunity().getId(), communityId))
                .map(SocialCircle::getId)
                .collect(Collectors.toList());
        if (communityCircleIds.isEmpty()) {
            return 0L;
        }
        List<SocialCircleCapability> caps = capabilityRepository.findByCircleIdIn(communityCircleIds);
        List<Long> ledgerCircleIds = caps.stream()
                .filter(c -> "KITTY_LEDGER".equals(c.getCapabilityCode()) && Boolean.TRUE.equals(c.getEnabled()))
                .map(SocialCircleCapability::getCircleId)
                .distinct()
                .collect(Collectors.toList());
        return countActiveKittyCyclesForCircles(ledgerCircleIds);
    }

    private long countActiveKittyCyclesForCircles(Collection<Long> circleIds) {
        if (circleIds == null || circleIds.isEmpty()) {
            return 0L;
        }
        Set<Long> ids = Set.copyOf(circleIds);
        List<KittyPartyCycle> activeCycles = kittyCycleRepository.findByStatus("ACTIVE");
        if (activeCycles == null) {
            return 0L;
        }
        return activeCycles.stream()
                .filter(c -> c.getCircle() != null && ids.contains(c.getCircle().getId()))
                .count();
    }

    private Set<String> resolveInitialCapabilities(Set<String> requested, String category) {
        Set<String> enabled = new LinkedHashSet<>();
        if (requested == null) {
            if (category.contains("KITTY")) {
                enabled.addAll(KITTY_DEFAULT_CAPABILITIES);
            } else {
                enabled.addAll(SOCIAL_DEFAULT_CAPABILITIES);
            }
        } else {
            for (String code : requested) {
                enabled.add(normalizeCapability(code));
            }
        }
        enabled.add("MEMBERSHIP");
        return enabled;
    }

    private void validateCircleSettings(Integer maxMembers, Integer maxExternalMembers, boolean allowExternal) {
        if (maxMembers != null && maxMembers <= 0) {
            throw new IllegalArgumentException("maxMembers must be positive");
        }
        if (maxExternalMembers != null && maxExternalMembers < 0) {
            throw new IllegalArgumentException("maxExternalMembers cannot be negative");
        }
        if (allowExternal && maxExternalMembers != null && maxMembers != null
                && maxExternalMembers > maxMembers) {
            throw new IllegalArgumentException("maxExternalMembers cannot exceed maxMembers");
        }
    }

    private String normalizeCategory(String raw) {
        String category = raw == null || raw.isBlank() ? "GENERAL_SOCIAL" : raw.trim().toUpperCase(Locale.ROOT);
        if (category.length() > 50) {
            throw new IllegalArgumentException("Category code is too long");
        }
        return category;
    }

    private String normalizePrivacy(String raw, String defaultValue) {
        if (raw == null || raw.isBlank()) {
            if (defaultValue != null) return defaultValue;
            throw new IllegalArgumentException("privacyType is required");
        }
        String privacy = raw.trim().toUpperCase(Locale.ROOT);
        if (!PRIVACY_TYPES.contains(privacy)) {
            throw new IllegalArgumentException("Invalid privacy type: " + raw);
        }
        return privacy;
    }

    private String normalizeCapability(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Capability code is required");
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_CAPABILITY_SET.contains(code)) {
            throw new IllegalArgumentException("Unsupported capability: " + raw);
        }
        return code;
    }

    private static String normalizeLegacySource(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Legacy source system is required");
        }
        String source = raw.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("KITTY_CIRCLE", "SOCIAL_GROUP").contains(source)) {
            throw new IllegalArgumentException("Unsupported legacy source system: " + raw);
        }
        return source;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String generateInviteToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
