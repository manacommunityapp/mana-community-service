package com.manacommunity.api.socialhub.service;

import com.manacommunity.api.social.entity.SocialGroup;
import com.manacommunity.api.social.entity.SocialGroupMember;
import com.manacommunity.api.social.repository.SocialGroupMemberRepository;
import com.manacommunity.api.social.repository.SocialGroupRepository;
import com.manacommunity.api.socialcircle.entity.KittyPartyCircle;
import com.manacommunity.api.socialcircle.entity.KittyPartyMember;
import com.manacommunity.api.socialcircle.repository.KittyPartyCircleRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyMemberRepository;
import com.manacommunity.api.socialhub.entity.SocialCircle;
import com.manacommunity.api.socialhub.entity.SocialCircleLegacyMap;
import com.manacommunity.api.socialhub.entity.SocialCircleMember;
import com.manacommunity.api.socialhub.repository.SocialCircleLegacyMapRepository;
import com.manacommunity.api.socialhub.repository.SocialCircleMemberRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Provisions and synchronizes backing legacy module projections
 * ({@code KittyPartyCircle} for Kitty Ledger / Tambola / Feed / Vendors and
 * {@code SocialGroup} for real-time Chat / Gatherings / Expenses) so every
 * unified Social Hub circle—and every capability toggled on later—works
 * immediately without dead placeholders.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialHubBridgeService {

    private static final String SOURCE_KITTY_CIRCLE = "KITTY_CIRCLE";
    private static final String SOURCE_SOCIAL_GROUP = "SOCIAL_GROUP";
    private static final String MIGRATION_BATCH = "HUB_AUTO_PROVISION";

    private final SocialCircleLegacyMapRepository legacyMapRepository;
    private final SocialCircleMemberRepository hubMemberRepository;
    private final KittyPartyCircleRepository kittyCircleRepository;
    private final KittyPartyMemberRepository kittyMemberRepository;
    private final SocialGroupRepository socialGroupRepository;
    private final SocialGroupMemberRepository socialGroupMemberRepository;

    @Transactional
    public void ensureBridges(SocialCircle circle, AppUser actor, Set<String> enabledCapabilities) {
        if (circle == null || circle.getId() == null) {
            return;
        }
        List<SocialCircleLegacyMap> existing = legacyMapRepository.findByCircleId(circle.getId());
        boolean hasKittyBridge = existing.stream()
                .anyMatch(m -> SOURCE_KITTY_CIRCLE.equalsIgnoreCase(m.getSourceSystem()));
        boolean hasGroupBridge = existing.stream()
                .anyMatch(m -> SOURCE_SOCIAL_GROUP.equalsIgnoreCase(m.getSourceSystem()));

        String categoryUpper = circle.getCategoryCode() != null
                ? circle.getCategoryCode().toUpperCase(Locale.ROOT)
                : "";
        Set<String> caps = enabledCapabilities != null ? enabledCapabilities : Set.of();

        boolean needsKittyBridge = categoryUpper.contains("KITTY")
                || categoryUpper.contains("LADIES")
                || caps.contains("KITTY_LEDGER")
                || caps.contains("GAMES")
                || caps.contains("VENDORS")
                || caps.contains("FEED_POLLS")
                || caps.contains("EVENTS")
                || caps.contains("EXPENSES");

        boolean needsGroupBridge = !categoryUpper.contains("KITTY")
                || caps.contains("CHAT")
                || caps.contains("EVENTS")
                || caps.contains("EXPENSES");

        OffsetDateTime now = OffsetDateTime.now();

        if (needsKittyBridge && !hasKittyBridge && circle.getCommunity() != null) {
            AppUser creator = actor != null ? actor : circle.getCreatedBy();
            if (creator != null) {
                KittyPartyCircle kitty = KittyPartyCircle.builder()
                        .community(circle.getCommunity())
                        .circleName(circle.getName())
                        .description(circle.getDescription())
                        .categoryCode(mapKittyCategory(categoryUpper))
                        .privacyType(circle.getPrivacyType() != null ? circle.getPrivacyType() : "PRIVATE")
                        .approvalRequired(!Boolean.FALSE.equals(circle.getApprovalRequired()))
                        .maxMembers(circle.getMaxMembers() != null ? circle.getMaxMembers() : 20)
                        .allowExternalMembers(Boolean.TRUE.equals(circle.getAllowExternalMembers()))
                        .maxExternalMembers(circle.getMaxExternalMembers() != null ? circle.getMaxExternalMembers() : 4)
                        .timezone(circle.getTimezone() != null ? circle.getTimezone() : "Asia/Kolkata")
                        .status("ACTIVE")
                        .createdBy(creator)
                        .build();
                KittyPartyCircle savedKitty = kittyCircleRepository.save(kitty);
                legacyMapRepository.save(SocialCircleLegacyMap.builder()
                        .sourceSystem(SOURCE_KITTY_CIRCLE)
                        .sourceId(savedKitty.getId())
                        .circleId(circle.getId())
                        .migratedAt(now)
                        .migrationBatch(MIGRATION_BATCH)
                        .build());
                log.info("Provisioned KITTY_CIRCLE bridge kittyId={} for hub circleId={}",
                        savedKitty.getId(), circle.getId());
            }
        }

        if (needsGroupBridge && !hasGroupBridge && circle.getCommunity() != null) {
            AppUser creator = actor != null ? actor : circle.getCreatedBy();
            if (creator != null) {
                int activeMembers = (int) Math.max(1L,
                        hubMemberRepository.countByCircleIdAndStatus(circle.getId(), "ACTIVE"));
                SocialGroup group = SocialGroup.builder()
                        .communityId(circle.getCommunity().getId())
                        .createdBy(creator.getId())
                        .name(circle.getName())
                        .description(circle.getDescription())
                        .groupType(mapGroupType(categoryUpper))
                        .isPrivate(!"COMMUNITY_PUBLIC".equalsIgnoreCase(circle.getPrivacyType()))
                        .maxMembers(circle.getMaxMembers() != null ? circle.getMaxMembers() : 50)
                        .memberCount(activeMembers)
                        .isActive(true)
                        .build();
                SocialGroup savedGroup = socialGroupRepository.save(group);
                legacyMapRepository.save(SocialCircleLegacyMap.builder()
                        .sourceSystem(SOURCE_SOCIAL_GROUP)
                        .sourceId(savedGroup.getId())
                        .circleId(circle.getId())
                        .migratedAt(now)
                        .migrationBatch(MIGRATION_BATCH)
                        .build());
                log.info("Provisioned SOCIAL_GROUP bridge groupId={} for hub circleId={}",
                        savedGroup.getId(), circle.getId());
            }
        }

        syncMembers(circle);
    }

    @Transactional
    public void syncMembers(SocialCircle circle) {
        if (circle == null || circle.getId() == null) {
            return;
        }
        List<SocialCircleLegacyMap> maps = legacyMapRepository.findByCircleId(circle.getId());
        if (maps == null || maps.isEmpty()) {
            return;
        }
        List<SocialCircleMember> hubMembers = hubMemberRepository.findByCircleId(circle.getId());
        if (hubMembers == null || hubMembers.isEmpty()) {
            return;
        }

        Long kittyId = maps.stream()
                .filter(m -> SOURCE_KITTY_CIRCLE.equalsIgnoreCase(m.getSourceSystem()))
                .map(SocialCircleLegacyMap::getSourceId)
                .findFirst()
                .orElse(null);

        Long groupId = maps.stream()
                .filter(m -> SOURCE_SOCIAL_GROUP.equalsIgnoreCase(m.getSourceSystem()))
                .map(SocialCircleLegacyMap::getSourceId)
                .findFirst()
                .orElse(null);

        KittyPartyCircle kittyCircle = kittyId != null
                ? kittyCircleRepository.findById(kittyId).orElse(null)
                : null;
        SocialGroup socialGroup = groupId != null
                ? socialGroupRepository.findById(groupId).orElse(null)
                : null;

        LocalDateTime localNow = LocalDateTime.now();

        for (SocialCircleMember hm : hubMembers) {
            if (hm.getUser() == null || hm.getUser().getId() == null) {
                continue;
            }
            Long userId = hm.getUser().getId();
            boolean isActive = "ACTIVE".equalsIgnoreCase(hm.getStatus());

            if (kittyCircle != null) {
                Optional<KittyPartyMember> existingKm =
                        kittyMemberRepository.findByCircleIdAndUserId(kittyCircle.getId(), userId);
                if (existingKm.isPresent()) {
                    KittyPartyMember km = existingKm.get();
                    km.setRoleCode(mapKittyRole(hm.getRoleCode()));
                    km.setMembershipStatus(isActive ? "ACTIVE" : normalizeLegacyMemberStatus(hm.getStatus()));
                    km.setIsExternal(Boolean.TRUE.equals(hm.getIsExternal()));
                    if (isActive && km.getJoinedAt() == null) {
                        km.setJoinedAt(localNow);
                    }
                    kittyMemberRepository.save(km);
                } else if (isActive && kittyCircle.getCommunity() != null) {
                    kittyMemberRepository.save(KittyPartyMember.builder()
                            .circle(kittyCircle)
                            .user(hm.getUser())
                            .community(kittyCircle.getCommunity())
                            .roleCode(mapKittyRole(hm.getRoleCode()))
                            .membershipStatus("ACTIVE")
                            .isExternal(Boolean.TRUE.equals(hm.getIsExternal()))
                            .externalSocietyName(hm.getExternalSocietyName())
                            .joinedAt(localNow)
                            .approvedAt(localNow)
                            .build());
                }
            }

            if (socialGroup != null) {
                Optional<SocialGroupMember> existingGm =
                        socialGroupMemberRepository.findByGroupIdAndUserId(socialGroup.getId(), userId);
                if (isActive) {
                    String mappedRole = isHubAdminRole(hm.getRoleCode()) ? "ADMIN" : "MEMBER";
                    if (existingGm.isPresent()) {
                        SocialGroupMember gm = existingGm.get();
                        if (!Objects.equals(gm.getRole(), mappedRole)) {
                            gm.setRole(mappedRole);
                            socialGroupMemberRepository.save(gm);
                        }
                    } else {
                        socialGroupMemberRepository.save(SocialGroupMember.builder()
                                .groupId(socialGroup.getId())
                                .userId(userId)
                                .role(mappedRole)
                                .build());
                    }
                } else if (existingGm.isPresent()) {
                    socialGroupMemberRepository.delete(existingGm.get());
                }
            }
        }

        if (socialGroup != null) {
            int count = (int) Math.max(0, socialGroupMemberRepository.findByGroupId(socialGroup.getId()).size());
            socialGroup.setMemberCount(count);
            socialGroupRepository.save(socialGroup);
        }
    }

    private static String mapKittyCategory(String categoryUpper) {
        if (categoryUpper.contains("BOOK")) return "BOOK_CLUB";
        if (categoryUpper.contains("FITNESS")) return "FITNESS_SPORTS";
        if (categoryUpper.contains("LADIES") || categoryUpper.contains("WOMEN")) return "LADIES_CLUB";
        if (categoryUpper.contains("SENIOR")) return "SENIOR_CITIZENS";
        if (categoryUpper.contains("KITTY")) return "KITTY_PARTY";
        return "GENERAL_SOCIAL";
    }

    private static String mapGroupType(String categoryUpper) {
        if (categoryUpper.contains("BOOK")) return "BOOK_CLUB";
        if (categoryUpper.contains("FITNESS")) return "FITNESS";
        if (categoryUpper.contains("SENIOR")) return "SENIORS";
        if (categoryUpper.contains("LADIES") || categoryUpper.contains("WOMEN")) return "LADIES";
        if (categoryUpper.contains("PARENT")) return "PARENTS";
        if (categoryUpper.contains("HOBBY")) return "HOBBY";
        return "INTEREST";
    }

    private static String mapKittyRole(String roleCode) {
        if (roleCode == null) return "MEMBER";
        String upper = roleCode.toUpperCase(Locale.ROOT);
        if (Set.of("OWNER", "ADMIN", "TREASURER", "HOST", "MEMBER").contains(upper)) {
            return upper;
        }
        return "MEMBER";
    }

    private static boolean isHubAdminRole(String roleCode) {
        return roleCode != null && Set.of("OWNER", "ADMIN").contains(roleCode.toUpperCase(Locale.ROOT));
    }

    private static String normalizeLegacyMemberStatus(String status) {
        if (status == null) return "REMOVED";
        String upper = status.toUpperCase(Locale.ROOT);
        if (Set.of("LEFT", "REMOVED", "SUSPENDED").contains(upper)) {
            return upper;
        }
        return "REMOVED";
    }
}
