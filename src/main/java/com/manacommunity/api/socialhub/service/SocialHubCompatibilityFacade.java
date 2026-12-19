package com.manacommunity.api.socialhub.service;

import com.manacommunity.api.social.entity.SocialGroup;
import com.manacommunity.api.socialcircle.dto.KittyPartyCircleDtos;
import com.manacommunity.api.socialhub.config.SocialHubFeatureFlags;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.CircleResponse;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Phase 3 legacy compatibility facade for circle read endpoints.
 *
 * <p>When {@code social.hub.compat-read-enabled} is on for the caller's
 * community, legacy read endpoints are served from the unified
 * {@code social_circle} projection and mapped back to the legacy response
 * shape using {@code social_circle_legacy_map}. When
 * {@code social.hub.dual-run-enabled} is on, the other projection is computed
 * for read-only telemetry without altering the returned response (except when
 * compatibility mode is already the configured response mode).</p>
 *
 * <p>Writes are intentionally not routed through this facade yet; legacy
 * write endpoints remain authoritative until canonical write ownership /
 * dual-write is approved and enabled.</p>
 */
@Service
@RequiredArgsConstructor
public class SocialHubCompatibilityFacade {

    public static final String SOURCE_KITTY_CIRCLE = "KITTY_CIRCLE";
    public static final String SOURCE_SOCIAL_GROUP = "SOCIAL_GROUP";

    private final SocialHubCircleService hubCircleService;
    private final SocialHubFeatureFlags featureFlags;
    private final SocialHubDualRunTelemetry telemetry;

    // ---------------------------------------------------------------------
    // Legacy kitty circle reads
    // ---------------------------------------------------------------------

    public Page<KittyPartyCircleDtos.CircleResponse> getKittyMyCircles(
            AppUser viewer,
            Pageable pageable,
            Supplier<Page<KittyPartyCircleDtos.CircleResponse>> legacyLoader
    ) {
        Long communityId = communityId(viewer);
        Supplier<Page<KittyPartyCircleDtos.CircleResponse>> hubLoader = () -> hubCircleService
                .getMyCirclesByLegacySource(viewer, SOURCE_KITTY_CIRCLE, pageable)
                .map(this::toLegacyKittyCircle);
        return readPage("kitty.circles.my", communityId, legacyLoader, hubLoader,
                this::compareKittyCirclePages);
    }

    public Page<KittyPartyCircleDtos.CircleResponse> discoverKittyCircles(
            AppUser viewer,
            String categoryCode,
            Pageable pageable,
            Supplier<Page<KittyPartyCircleDtos.CircleResponse>> legacyLoader
    ) {
        Long communityId = communityId(viewer);
        Supplier<Page<KittyPartyCircleDtos.CircleResponse>> hubLoader = () -> hubCircleService
                .discoverCirclesByLegacySource(viewer, SOURCE_KITTY_CIRCLE, categoryCode, pageable)
                .map(this::toLegacyKittyCircle);
        return readPage("kitty.circles.discover", communityId, legacyLoader, hubLoader,
                this::compareKittyCirclePages);
    }

    public KittyPartyCircleDtos.CircleResponse getKittyCircleDetails(
            AppUser viewer,
            Long legacyCircleId,
            Supplier<KittyPartyCircleDtos.CircleResponse> legacyLoader
    ) {
        Long communityId = communityId(viewer);
        Supplier<KittyPartyCircleDtos.CircleResponse> hubLoader = () -> toLegacyKittyCircle(
                hubCircleService.getCircleDetailsByLegacySource(viewer, SOURCE_KITTY_CIRCLE, legacyCircleId));
        return readSingle("kitty.circles.details", communityId, legacyLoader, hubLoader,
                this::diffKittyCircle);
    }

    // ---------------------------------------------------------------------
    // Legacy social group reads
    // ---------------------------------------------------------------------

    public Page<SocialGroup> getSocialGroups(
            AppUser viewer,
            String groupType,
            Pageable pageable,
            Supplier<Page<SocialGroup>> legacyLoader
    ) {
        Long communityId = communityId(viewer);
        Supplier<Page<SocialGroup>> hubLoader = () -> hubCircleService
                .discoverCirclesByLegacySource(viewer, SOURCE_SOCIAL_GROUP, groupType, pageable)
                .map(this::toLegacySocialGroup);
        return readPage("social.groups.list", communityId, legacyLoader, hubLoader,
                this::compareSocialGroupPages);
    }

    public List<SocialGroup> getMySocialGroups(
            AppUser viewer,
            Supplier<List<SocialGroup>> legacyLoader
    ) {
        Long communityId = communityId(viewer);
        Supplier<List<SocialGroup>> hubLoader = () -> hubCircleService
                .getMyCirclesByLegacySource(viewer, SOURCE_SOCIAL_GROUP, Pageable.unpaged())
                .map(this::toLegacySocialGroup)
                .getContent();
        return readSingle("social.groups.my", communityId, legacyLoader, hubLoader,
                this::compareSocialGroupLists);
    }

    public SocialGroup getSocialGroupDetails(
            AppUser viewer,
            Long legacyGroupId,
            Supplier<SocialGroup> legacyLoader
    ) {
        Long communityId = communityId(viewer);
        Supplier<SocialGroup> hubLoader = () -> toLegacySocialGroup(
                hubCircleService.getCircleDetailsByLegacySource(viewer, SOURCE_SOCIAL_GROUP, legacyGroupId));
        return readSingle("social.groups.details", communityId, legacyLoader, hubLoader,
                this::diffSocialGroup);
    }

    // ---------------------------------------------------------------------
    // Response mapping: unified hub -> legacy response shapes
    // ---------------------------------------------------------------------

    private KittyPartyCircleDtos.CircleResponse toLegacyKittyCircle(CircleResponse hub) {
        return KittyPartyCircleDtos.CircleResponse.builder()
                .id(legacyId(hub))
                .communityId(hub.getCommunityId())
                .circleName(hub.getName())
                .description(hub.getDescription())
                .categoryCode(hub.getCategoryCode())
                .privacyType(hub.getPrivacyType())
                .approvalRequired(hub.getApprovalRequired())
                .maxMembers(hub.getMaxMembers())
                .allowExternalMembers(hub.getAllowExternalMembers())
                .maxExternalMembers(hub.getMaxExternalMembers())
                .externalMembersCount(hub.getExternalMembersCount())
                .currentMembersCount(hub.getCurrentMembersCount())
                .status(hub.getStatus())
                .createdById(hub.getCreatedById())
                .createdByName(hub.getCreatedByName())
                .createdAt(toLocalDateTime(hub.getCreatedAt()))
                .currentUserRole(hub.getCurrentUserRole())
                .build();
    }

    private SocialGroup toLegacySocialGroup(CircleResponse hub) {
        return SocialGroup.builder()
                .id(legacyId(hub))
                .communityId(hub.getCommunityId())
                .createdBy(hub.getCreatedById())
                .name(hub.getName())
                .description(hub.getDescription())
                .groupType(hub.getCategoryCode() != null ? hub.getCategoryCode() : "INTEREST")
                .coverImage(hub.getCoverImageUrl())
                .isPrivate(!isCommunityPublic(hub.getPrivacyType()))
                .maxMembers(hub.getMaxMembers() != null ? hub.getMaxMembers() : 50)
                .memberCount(hub.getCurrentMembersCount() != null
                        ? Math.toIntExact(hub.getCurrentMembersCount()) : 0)
                .isActive("ACTIVE".equalsIgnoreCase(hub.getStatus()))
                .createdAt(hub.getCreatedAt())
                .isMember(Boolean.TRUE.equals(hub.getIsMember()))
                .build();
    }

    private Long legacyId(CircleResponse hub) {
        return hub.getLegacySourceId() != null ? hub.getLegacySourceId() : hub.getId();
    }

    private java.time.LocalDateTime toLocalDateTime(OffsetDateTime value) {
        return value != null ? value.toLocalDateTime() : null;
    }

    private boolean isCommunityPublic(String privacyType) {
        return "COMMUNITY_PUBLIC".equalsIgnoreCase(privacyType);
    }

    // ---------------------------------------------------------------------
    // Flag orchestration
    // ---------------------------------------------------------------------

    private <T> Page<T> readPage(
            String operation,
            Long communityId,
            Supplier<Page<T>> legacyLoader,
            Supplier<Page<T>> hubLoader,
            BiFunction<Page<T>, Page<T>, List<String>> comparator
    ) {
        boolean compat = featureFlags.isCompatReadEnabled(communityId);
        boolean dualRun = featureFlags.isDualRunEnabled(communityId);
        if (compat) {
            Page<T> hubResult = hubLoader.get();
            if (dualRun) {
                compareSafely(operation, communityId, legacyLoader, hubResult, comparator);
            }
            return hubResult;
        }
        Page<T> legacyResult = legacyLoader.get();
        if (dualRun) {
            compareAgainstHubLoader(operation, communityId, legacyResult, hubLoader, comparator);
        }
        return legacyResult;
    }

    private <T> T readSingle(
            String operation,
            Long communityId,
            Supplier<T> legacyLoader,
            Supplier<T> hubLoader,
            BiFunction<T, T, List<String>> comparator
    ) {
        boolean compat = featureFlags.isCompatReadEnabled(communityId);
        boolean dualRun = featureFlags.isDualRunEnabled(communityId);
        if (compat) {
            T hubResult = hubLoader.get();
            if (dualRun) {
                compareSafely(operation, communityId, legacyLoader, hubResult, comparator);
            }
            return hubResult;
        }
        T legacyResult = legacyLoader.get();
        if (dualRun) {
            compareAgainstHubLoader(operation, communityId, legacyResult, hubLoader, comparator);
        }
        return legacyResult;
    }

    private <T> void compareSafely(
            String operation,
            Long communityId,
            Supplier<T> legacyLoader,
            T hubResult,
            BiFunction<T, T, List<String>> comparator
    ) {
        try {
            T legacyResult = legacyLoader.get();
            List<String> differences = comparator.apply(legacyResult, hubResult);
            record(operation, communityId, differences);
        } catch (Exception ex) {
            telemetry.recordError(operation, communityId, ex);
        }
    }

    private <T> void compareAgainstHubLoader(
            String operation,
            Long communityId,
            T legacyResult,
            Supplier<T> hubLoader,
            BiFunction<T, T, List<String>> comparator
    ) {
        try {
            T hubResult = hubLoader.get();
            List<String> differences = comparator.apply(legacyResult, hubResult);
            record(operation, communityId, differences);
        } catch (Exception ex) {
            telemetry.recordError(operation, communityId, ex);
        }
    }

    private void record(String operation, Long communityId, List<String> differences) {
        if (differences == null || differences.isEmpty()) {
            telemetry.recordMatch(operation, communityId);
        } else {
            telemetry.recordMismatch(operation, communityId, differences);
        }
    }

    private Long communityId(AppUser viewer) {
        if (viewer == null || viewer.getCommunity() == null) {
            return null;
        }
        return viewer.getCommunity().getId();
    }

    // ---------------------------------------------------------------------
    // Read-only dual-run comparisons
    // ---------------------------------------------------------------------

    private List<String> compareKittyCirclePages(
            Page<KittyPartyCircleDtos.CircleResponse> legacy,
            Page<KittyPartyCircleDtos.CircleResponse> hub
    ) {
        return comparePages(legacy, hub, KittyPartyCircleDtos.CircleResponse::getId, this::diffKittyCircle);
    }

    private List<String> compareSocialGroupPages(Page<SocialGroup> legacy, Page<SocialGroup> hub) {
        return comparePages(legacy, hub, SocialGroup::getId, this::diffSocialGroup);
    }

    private List<String> compareSocialGroupLists(List<SocialGroup> legacy, List<SocialGroup> hub) {
        List<String> differences = new ArrayList<>();
        if (legacy == null || hub == null) {
            if (legacy != hub) {
                differences.add("list:nullness");
            }
            return differences;
        }
        Map<Long, SocialGroup> legacyById = indexById(legacy, SocialGroup::getId);
        Map<Long, SocialGroup> hubById = indexById(hub, SocialGroup::getId);
        compareIdSets(legacyById, hubById, differences);
        for (Long id : commonIds(legacyById, hubById)) {
            differences.addAll(diffSocialGroup(legacyById.get(id), hubById.get(id)));
        }
        return differences;
    }

    private <T> List<String> comparePages(
            Page<T> legacy,
            Page<T> hub,
            Function<T, Long> idExtractor,
            BiFunction<T, T, List<String>> itemComparator
    ) {
        List<String> differences = new ArrayList<>();
        if (legacy == null || hub == null) {
            if (legacy != hub) {
                differences.add("page:nullness");
            }
            return differences;
        }
        if (legacy.getTotalElements() != hub.getTotalElements()) {
            differences.add("page.totalElements:" + legacy.getTotalElements() + "!=" + hub.getTotalElements());
        }
        Map<Long, T> legacyById = indexById(legacy.getContent(), idExtractor);
        Map<Long, T> hubById = indexById(hub.getContent(), idExtractor);
        compareIdSets(legacyById, hubById, differences);
        for (Long id : commonIds(legacyById, hubById)) {
            differences.addAll(itemComparator.apply(legacyById.get(id), hubById.get(id)));
        }
        return differences;
    }

    private <T> Map<Long, T> indexById(List<T> values, Function<T, Long> idExtractor) {
        Map<Long, T> indexed = new LinkedHashMap<>();
        if (values == null) {
            return indexed;
        }
        for (T value : values) {
            if (value != null) {
                indexed.putIfAbsent(idExtractor.apply(value), value);
            }
        }
        return indexed;
    }

    private void compareIdSets(Map<Long, ?> legacyById, Map<Long, ?> hubById, List<String> differences) {
        for (Long id : legacyById.keySet()) {
            if (!hubById.containsKey(id)) {
                differences.add("missingInHub:" + id);
            }
        }
        for (Long id : hubById.keySet()) {
            if (!legacyById.containsKey(id)) {
                differences.add("missingInLegacy:" + id);
            }
        }
    }

    private List<Long> commonIds(Map<Long, ?> legacyById, Map<Long, ?> hubById) {
        List<Long> ids = new ArrayList<>();
        for (Long id : legacyById.keySet()) {
            if (hubById.containsKey(id)) {
                ids.add(id);
            }
        }
        return ids;
    }

    private List<String> diffKittyCircle(
            KittyPartyCircleDtos.CircleResponse legacy,
            KittyPartyCircleDtos.CircleResponse hub
    ) {
        List<String> differences = new ArrayList<>();
        if (legacy == null || hub == null) {
            if (legacy != hub) {
                differences.add("circle:nullness");
            }
            return differences;
        }
        Long id = legacy.getId();
        addIfDifferent(differences, id, "id", legacy.getId(), hub.getId());
        addIfDifferent(differences, id, "communityId", legacy.getCommunityId(), hub.getCommunityId());
        addIfDifferent(differences, id, "circleName", legacy.getCircleName(), hub.getCircleName());
        addIfDifferent(differences, id, "description", legacy.getDescription(), hub.getDescription());
        addIfDifferentIgnoreCase(differences, id, "categoryCode", legacy.getCategoryCode(), hub.getCategoryCode());
        addIfDifferentIgnoreCase(differences, id, "privacyType", legacy.getPrivacyType(), hub.getPrivacyType());
        addIfDifferent(differences, id, "approvalRequired", legacy.getApprovalRequired(), hub.getApprovalRequired());
        addIfDifferent(differences, id, "maxMembers", legacy.getMaxMembers(), hub.getMaxMembers());
        addIfDifferent(differences, id, "allowExternalMembers",
                legacy.getAllowExternalMembers(), hub.getAllowExternalMembers());
        addIfDifferent(differences, id, "maxExternalMembers",
                legacy.getMaxExternalMembers(), hub.getMaxExternalMembers());
        addIfDifferent(differences, id, "externalMembersCount",
                legacy.getExternalMembersCount(), hub.getExternalMembersCount());
        addIfDifferent(differences, id, "currentMembersCount",
                legacy.getCurrentMembersCount(), hub.getCurrentMembersCount());
        addIfDifferentIgnoreCase(differences, id, "status", legacy.getStatus(), hub.getStatus());
        addIfDifferent(differences, id, "createdById", legacy.getCreatedById(), hub.getCreatedById());
        addIfDifferentIgnoreCase(differences, id, "currentUserRole",
                legacy.getCurrentUserRole(), hub.getCurrentUserRole());
        return differences;
    }

    private List<String> diffSocialGroup(SocialGroup legacy, SocialGroup hub) {
        List<String> differences = new ArrayList<>();
        if (legacy == null || hub == null) {
            if (legacy != hub) {
                differences.add("group:nullness");
            }
            return differences;
        }
        Long id = legacy.getId();
        addIfDifferent(differences, id, "id", legacy.getId(), hub.getId());
        addIfDifferent(differences, id, "communityId", legacy.getCommunityId(), hub.getCommunityId());
        addIfDifferent(differences, id, "createdBy", legacy.getCreatedBy(), hub.getCreatedBy());
        addIfDifferent(differences, id, "name", legacy.getName(), hub.getName());
        addIfDifferent(differences, id, "description", legacy.getDescription(), hub.getDescription());
        addIfDifferentIgnoreCase(differences, id, "groupType", legacy.getGroupType(), hub.getGroupType());
        addIfDifferent(differences, id, "coverImage", legacy.getCoverImage(), hub.getCoverImage());
        addIfDifferent(differences, id, "isPrivate", legacy.isPrivate(), hub.isPrivate());
        addIfDifferent(differences, id, "maxMembers", legacy.getMaxMembers(), hub.getMaxMembers());
        addIfDifferent(differences, id, "memberCount", legacy.getMemberCount(), hub.getMemberCount());
        addIfDifferent(differences, id, "isActive", legacy.isActive(), hub.isActive());
        addIfDifferent(differences, id, "isMember", legacy.getIsMember(), hub.getIsMember());
        return differences;
    }

    private void addIfDifferent(List<String> differences, Long id, String field, Object legacy, Object hub) {
        if (!Objects.equals(legacy, hub)) {
            differences.add(id + "." + field);
        }
    }

    private void addIfDifferentIgnoreCase(List<String> differences, Long id, String field,
                                          String legacy, String hub) {
        if (!equalsIgnoreCaseSafe(legacy, hub)) {
            differences.add(id + "." + field);
        }
    }

    private boolean equalsIgnoreCaseSafe(String left, String right) {
        if (left == null || right == null) {
            return left == right;
        }
        return left.equalsIgnoreCase(right);
    }
}
