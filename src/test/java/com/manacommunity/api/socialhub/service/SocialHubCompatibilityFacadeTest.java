package com.manacommunity.api.socialhub.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.social.entity.SocialGroup;
import com.manacommunity.api.socialcircle.dto.KittyPartyCircleDtos;
import com.manacommunity.api.socialhub.config.SocialHubFeatureFlags;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.CircleResponse;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Social Hub Legacy Compatibility Facade Test Suite")
class SocialHubCompatibilityFacadeTest {

    @Mock private SocialHubCircleService hubCircleService;

    private SocialHubDualRunTelemetry telemetry;
    private AppUser viewer;
    private Pageable pageable;

    @BeforeEach
    void setUp() {
        telemetry = new SocialHubDualRunTelemetry();
        viewer = user(1L, 10L);
        pageable = PageRequest.of(0, 20);
    }

    @Test
    @DisplayName("Default-off flags return the legacy response and never call the hub projection")
    void defaultsOff_returnsLegacy() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                false, "", false, false, false, false, "", ""));
        KittyPartyCircleDtos.CircleResponse legacy = legacyKittyCircle(77L, "Legacy");

        KittyPartyCircleDtos.CircleResponse result = facade.getKittyCircleDetails(
                viewer, 77L, () -> legacy);

        assertSame(legacy, result);
        verifyNoInteractions(hubCircleService);
        assertEquals(0, telemetry.snapshot().comparisons());
    }

    @Test
    @DisplayName("Community allowlist exclusion keeps legacy behavior even when switches are on")
    void communityAllowlistExcluded_returnsLegacy() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "20", true, true, true, true, "", ""));
        Page<KittyPartyCircleDtos.CircleResponse> legacyPage =
                new PageImpl<>(List.of(legacyKittyCircle(77L, "Legacy")), pageable, 1);

        Page<KittyPartyCircleDtos.CircleResponse> result = facade.getKittyMyCircles(
                viewer, pageable, () -> legacyPage);

        assertSame(legacyPage, result);
        verifyNoInteractions(hubCircleService);
        assertEquals(0, telemetry.snapshot().comparisons());
    }

    @Test
    @DisplayName("Compatibility reads map kitty circles from the unified model into legacy DTO shape")
    void compatRead_mapsKittyCirclesFromHub() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, true, false, "", ""));
        OffsetDateTime createdAt = OffsetDateTime.parse("2026-12-18T10:15:30+05:30");
        CircleResponse hub = hubCircle(100L, 10L, "Rose Circle", "KITTY_CIRCLE", 77L);
        hub.setCreatedAt(createdAt);
        when(hubCircleService.getCircleDetailsByLegacySource(viewer, "KITTY_CIRCLE", 77L))
                .thenReturn(hub);

        KittyPartyCircleDtos.CircleResponse result = facade.getKittyCircleDetails(
                viewer, 77L, () -> {
                    throw new AssertionError("Legacy loader must not run when compatibility reads are on");
                });

        assertNotNull(result);
        assertEquals(77L, result.getId());
        assertEquals(10L, result.getCommunityId());
        assertEquals("Rose Circle", result.getCircleName());
        assertEquals("KITTY_PARTY", result.getCategoryCode());
        assertEquals("PRIVATE", result.getPrivacyType());
        assertEquals(LocalDateTime.of(2026, 12, 18, 10, 15, 30), result.getCreatedAt());
        assertEquals(2L, result.getCurrentMembersCount());
        assertEquals("OWNER", result.getCurrentUserRole());
        verify(hubCircleService).getCircleDetailsByLegacySource(viewer, "KITTY_CIRCLE", 77L);
    }

    @Test
    @DisplayName("Compatibility reads map social groups from the unified model into legacy entities")
    void compatRead_mapsSocialGroupsFromHub() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, true, false, "", ""));
        CircleResponse hub = hubCircle(101L, 10L, "Book Club", "SOCIAL_GROUP", 55L);
        hub.setCategoryCode("BOOK_CLUB");
        hub.setPrivacyType("COMMUNITY_PUBLIC");
        hub.setCoverImageUrl("/covers/book.jpg");
        hub.setStatus("ACTIVE");
        hub.setIsMember(true);
        when(hubCircleService.getCircleDetailsByLegacySource(viewer, "SOCIAL_GROUP", 55L))
                .thenReturn(hub);

        SocialGroup result = facade.getSocialGroupDetails(
                viewer, 55L, () -> {
                    throw new AssertionError("Legacy loader must not run when compatibility reads are on");
                });

        assertEquals(55L, result.getId());
        assertEquals(10L, result.getCommunityId());
        assertEquals(1L, result.getCreatedBy());
        assertEquals("Book Club", result.getName());
        assertEquals("BOOK_CLUB", result.getGroupType());
        assertEquals("/covers/book.jpg", result.getCoverImage());
        assertFalse(result.isPrivate());
        assertTrue(result.isActive());
        assertEquals(Boolean.TRUE, result.getIsMember());
        assertEquals(2, result.getMemberCount());
    }

    @Test
    @DisplayName("Compatibility list and discover calls delegate to source-filtered hub reads")
    void compatRead_usesSourceFilteredHubLists() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, true, false, "", ""));
        Page<CircleResponse> hubPage = new PageImpl<>(
                List.of(hubCircle(101L, 10L, "Book Club", "SOCIAL_GROUP", 55L)), pageable, 1);
        when(hubCircleService.discoverCirclesByLegacySource(viewer, "SOCIAL_GROUP", "BOOK_CLUB", pageable))
                .thenReturn(hubPage);

        Page<SocialGroup> result = facade.getSocialGroups(
                viewer, "BOOK_CLUB", pageable, () -> {
                    throw new AssertionError("Legacy loader must not run when compatibility reads are on");
                });

        assertEquals(1, result.getTotalElements());
        assertEquals(55L, result.getContent().get(0).getId());
        assertEquals(0, result.getPageable().getPageNumber());
        verify(hubCircleService).discoverCirclesByLegacySource(
                viewer, "SOCIAL_GROUP", "BOOK_CLUB", pageable);
    }

    @Test
    @DisplayName("Compatibility mode does not swallow hub authorization failures")
    void compatRead_securityFailurePropagates() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, true, false, "", ""));
        when(hubCircleService.getCircleDetailsByLegacySource(viewer, "SOCIAL_GROUP", 55L))
                .thenThrow(new SecurityException("User is not a member of this circle"));

        assertThrows(SecurityException.class, () -> facade.getSocialGroupDetails(
                viewer, 55L, () -> {
                    throw new AssertionError("Legacy loader must not run when compatibility reads are on");
                }));
    }

    @Test
    @DisplayName("Dual-run only returns the legacy response and records telemetry when projections match")
    void dualRunOnly_matchingProjectionRecordsMatch() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, false, true, "", ""));
        KittyPartyCircleDtos.CircleResponse legacy = legacyKittyCircle(77L, "Rose Circle");
        when(hubCircleService.getCircleDetailsByLegacySource(viewer, "KITTY_CIRCLE", 77L))
                .thenReturn(hubCircle(100L, 10L, "Rose Circle", "KITTY_CIRCLE", 77L));

        KittyPartyCircleDtos.CircleResponse result = facade.getKittyCircleDetails(
                viewer, 77L, () -> legacy);

        assertSame(legacy, result);
        assertEquals(1, telemetry.snapshot().comparisons());
        assertEquals(1, telemetry.snapshot().matches());
        assertEquals(0, telemetry.snapshot().mismatches());
        assertEquals(0, telemetry.snapshot().errors());
    }

    @Test
    @DisplayName("Dual-run mismatch is logged in telemetry without altering the legacy response")
    void dualRunOnly_mismatchDoesNotAlterLegacyResponse() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, false, true, "", ""));
        KittyPartyCircleDtos.CircleResponse legacy = legacyKittyCircle(77L, "Legacy Name");
        when(hubCircleService.getCircleDetailsByLegacySource(viewer, "KITTY_CIRCLE", 77L))
                .thenReturn(hubCircle(100L, 10L, "Hub Name", "KITTY_CIRCLE", 77L));

        KittyPartyCircleDtos.CircleResponse result = facade.getKittyCircleDetails(
                viewer, 77L, () -> legacy);

        assertSame(legacy, result);
        assertEquals("Legacy Name", result.getCircleName());
        assertEquals(1, telemetry.snapshot().mismatches());
        assertEquals(0, telemetry.snapshot().matches());
    }

    @Test
    @DisplayName("Dual-run comparison errors are captured and legacy response is returned")
    void dualRunOnly_hubErrorIsCaptured() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, false, true, "", ""));
        SocialGroup legacy = legacySocialGroup(55L, "Book Club");
        when(hubCircleService.getCircleDetailsByLegacySource(viewer, "SOCIAL_GROUP", 55L))
                .thenThrow(new IllegalStateException("projection failed"));

        SocialGroup result = facade.getSocialGroupDetails(viewer, 55L, () -> legacy);

        assertSame(legacy, result);
        assertEquals(1, telemetry.snapshot().errors());
        assertEquals(0, telemetry.snapshot().mismatches());
    }

    @Test
    @DisplayName("Compatibility plus dual-run returns hub projection and compares legacy in the background")
    void compatAndDualRun_returnsHubAndComparesLegacy() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, true, true, "", ""));
        KittyPartyCircleDtos.CircleResponse legacy = legacyKittyCircle(77L, "Legacy Name");
        when(hubCircleService.getCircleDetailsByLegacySource(viewer, "KITTY_CIRCLE", 77L))
                .thenReturn(hubCircle(100L, 10L, "Hub Name", "KITTY_CIRCLE", 77L));

        KittyPartyCircleDtos.CircleResponse result = facade.getKittyCircleDetails(
                viewer, 77L, () -> legacy);

        assertEquals("Hub Name", result.getCircleName());
        assertEquals(77L, result.getId());
        assertEquals(1, telemetry.snapshot().comparisons());
        assertEquals(1, telemetry.snapshot().mismatches());
    }

    @Test
    @DisplayName("Dual-run page comparison reports missing IDs and count mismatches")
    void dualRunOnly_pageMismatchReported() {
        SocialHubCompatibilityFacade facade = facade(new SocialHubFeatureFlags(
                true, "", true, false, false, true, "", ""));
        Page<KittyPartyCircleDtos.CircleResponse> legacy =
                new PageImpl<>(List.of(legacyKittyCircle(77L, "Rose Circle")), pageable, 1);
        Page<CircleResponse> hub = new PageImpl<>(
                List.of(hubCircle(100L, 10L, "Rose Circle", "KITTY_CIRCLE", 88L)), pageable, 1);
        when(hubCircleService.getMyCirclesByLegacySource(viewer, "KITTY_CIRCLE", pageable))
                .thenReturn(hub);

        Page<KittyPartyCircleDtos.CircleResponse> result = facade.getKittyMyCircles(
                viewer, pageable, () -> legacy);

        assertSame(legacy, result);
        assertEquals(1, telemetry.snapshot().mismatches());
    }

    private SocialHubCompatibilityFacade facade(SocialHubFeatureFlags flags) {
        return new SocialHubCompatibilityFacade(hubCircleService, flags, telemetry);
    }

    private static AppUser user(Long id, Long communityId) {
        Community community = new Community();
        community.setId(communityId);
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName("User " + id);
        user.setCommunity(community);
        return user;
    }

    private static CircleResponse hubCircle(Long id, Long communityId, String name,
                                            String sourceSystem, Long sourceId) {
        return CircleResponse.builder()
                .id(id)
                .communityId(communityId)
                .name(name)
                .description("Description")
                .categoryCode("KITTY_PARTY")
                .privacyType("PRIVATE")
                .approvalRequired(true)
                .maxMembers(20)
                .allowExternalMembers(false)
                .maxExternalMembers(3)
                .coverImageUrl("/cover.jpg")
                .timezone("Asia/Kolkata")
                .status("ACTIVE")
                .createdById(1L)
                .createdByName("Owner")
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .currentUserRole("OWNER")
                .isMember(true)
                .currentMembersCount(2L)
                .externalMembersCount(1L)
                .legacySourceSystem(sourceSystem)
                .legacySourceId(sourceId)
                .build();
    }

    private static KittyPartyCircleDtos.CircleResponse legacyKittyCircle(Long id, String name) {
        return KittyPartyCircleDtos.CircleResponse.builder()
                .id(id)
                .communityId(10L)
                .circleName(name)
                .description("Description")
                .categoryCode("KITTY_PARTY")
                .privacyType("PRIVATE")
                .approvalRequired(true)
                .maxMembers(20)
                .allowExternalMembers(false)
                .maxExternalMembers(3)
                .externalMembersCount(1L)
                .currentMembersCount(2L)
                .status("ACTIVE")
                .createdById(1L)
                .createdByName("Owner")
                .currentUserRole("OWNER")
                .build();
    }

    private static SocialGroup legacySocialGroup(Long id, String name) {
        return SocialGroup.builder()
                .id(id)
                .communityId(10L)
                .createdBy(1L)
                .name(name)
                .description("Description")
                .groupType("KITTY_PARTY")
                .coverImage("/cover.jpg")
                .isPrivate(true)
                .maxMembers(20)
                .memberCount(2)
                .isActive(true)
                .createdAt(OffsetDateTime.now())
                .isMember(true)
                .build();
    }
}
