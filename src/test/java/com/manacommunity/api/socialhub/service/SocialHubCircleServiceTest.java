package com.manacommunity.api.socialhub.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.socialhub.config.SocialHubFeatureFlags;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.*;
import com.manacommunity.api.socialhub.entity.*;
import com.manacommunity.api.socialhub.repository.*;
import com.manacommunity.api.socialcircle.repository.KittyPartyCycleRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Social Hub Circle Service Test Suite")
class SocialHubCircleServiceTest {

    @Mock private SocialCircleRepository circleRepository;
    @Mock private SocialCircleMemberRepository memberRepository;
    @Mock private SocialCircleCapabilityRepository capabilityRepository;
    @Mock private SocialCircleInvitationRepository invitationRepository;
    @Mock private SocialCircleJoinRequestRepository joinRequestRepository;
    @Mock private SocialCircleLegacyMapRepository legacyMapRepository;
    @Mock private AppUserRepository userRepository;
    @Mock private KittyPartyCycleRepository kittyCycleRepository;

    private SocialHubFeatureFlags featureFlags;
    private SocialHubAuthorizationService authorizationService;
    private SocialHubCircleService service;

    private Community community;
    private Community otherCommunity;
    private AppUser owner;
    private AppUser memberUser;
    private AppUser outsider;
    private SocialCircle circle;

    @BeforeEach
    void setUp() {
        featureFlags = new SocialHubFeatureFlags(true, "", true, true, "", "");
        authorizationService = new SocialHubAuthorizationService(
                circleRepository, memberRepository, capabilityRepository);
        service = new SocialHubCircleService(
                circleRepository, memberRepository, capabilityRepository,
                invitationRepository, joinRequestRepository, legacyMapRepository,
                authorizationService, featureFlags, userRepository, kittyCycleRepository);

        community = new Community();
        community.setId(10L);
        community.setName("Green Valley");

        otherCommunity = new Community();
        otherCommunity.setId(20L);
        otherCommunity.setName("Blue Valley");

        owner = user(1L, "Owner User", community);
        memberUser = user(2L, "Member User", community);
        outsider = user(3L, "Outsider User", community);

        circle = SocialCircle.builder()
                .id(100L)
                .community(community)
                .name("Rose Circle")
                .categoryCode("KITTY_PARTY")
                .privacyType("PRIVATE")
                .approvalRequired(true)
                .maxMembers(20)
                .allowExternalMembers(false)
                .maxExternalMembers(null)
                .timezone("Asia/Kolkata")
                .status("ACTIVE")
                .createdBy(owner)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .version(0L)
                .build();
    }

    @Test
    @DisplayName("Creating a circle makes the creator OWNER and initializes all capability rows")
    void createCircle_createsOwnerAndDefaultCapabilities() {
        when(circleRepository.save(any(SocialCircle.class))).thenAnswer(inv -> {
            SocialCircle c = inv.getArgument(0);
            c.setId(100L);
            return c;
        });
        when(memberRepository.save(any(SocialCircleMember.class))).thenAnswer(inv -> inv.getArgument(0));
        when(capabilityRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        CreateCircleRequest request = CreateCircleRequest.builder()
                .name("Rose Circle")
                .categoryCode("KITTY_PARTY")
                .privacyType("PRIVATE")
                .build();

        CircleResponse response = service.createCircle(owner, request);

        assertNotNull(response);
        assertEquals(100L, response.getId());
        assertEquals("OWNER", response.getCurrentUserRole());
        assertTrue(response.getIsMember());
        assertEquals(9, response.getCapabilities().size());
        assertTrue(capabilityEnabled(response, "MEMBERSHIP"));
        assertTrue(capabilityEnabled(response, "KITTY_LEDGER"));
        assertTrue(capabilityEnabled(response, "GAMES"));
        assertFalse(capabilityEnabled(response, "CHAT"));

        ArgumentCaptor<SocialCircleMember> memberCaptor = ArgumentCaptor.forClass(SocialCircleMember.class);
        verify(memberRepository).save(memberCaptor.capture());
        assertEquals("OWNER", memberCaptor.getValue().getRoleCode());
        assertEquals("ACTIVE", memberCaptor.getValue().getStatus());
        assertEquals(10L, memberCaptor.getValue().getCommunityId());
        assertEquals(1L, memberCaptor.getValue().getUser().getId());
    }

    @Test
    @DisplayName("Creating a circle without a community creates a standalone personal circle; null creator is denied")
    void createCircle_rejectsMissingCommunity() {
        CreateCircleRequest request = CreateCircleRequest.builder().name("Personal Book Club").build();
        assertThrows(SecurityException.class, () -> service.createCircle(null, request));

        AppUser noCommunity = user(9L, "No Society", null);
        when(circleRepository.save(any(SocialCircle.class))).thenAnswer(inv -> {
            SocialCircle saved = inv.getArgument(0);
            saved.setId(999L);
            return saved;
        });
        when(memberRepository.save(any(SocialCircleMember.class))).thenAnswer(inv -> inv.getArgument(0));
        when(capabilityRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        CircleResponse response = service.createCircle(noCommunity, request);
        assertNull(response.getCommunityId());
        assertTrue(Boolean.TRUE.equals(response.getAllowExternalMembers()));
        assertEquals("OWNER", response.getCurrentUserRole());
    }

    @Test
    @DisplayName("Private circle details are denied to a same-community non-member")
    void getCircleDetails_privateDeniedForNonMember() {
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 3L)).thenReturn(Optional.empty());

        assertThrows(SecurityException.class, () -> service.getCircleDetails(100L, outsider));
    }

    @Test
    @DisplayName("Community-public circle is denied to a user from another community")
    void getCircleDetails_crossCommunityDenied() {
        circle.setPrivacyType("COMMUNITY_PUBLIC");
        AppUser otherCommunityUser = user(4L, "Other Society", otherCommunity);
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 4L)).thenReturn(Optional.empty());

        assertThrows(SecurityException.class, () -> service.getCircleDetails(100L, otherCommunityUser));
    }

    @Test
    @DisplayName("Community-public circle is readable by a same-community non-member")
    void getCircleDetails_publicAllowedForSameCommunityNonMember() {
        circle.setPrivacyType("COMMUNITY_PUBLIC");
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 3L)).thenReturn(Optional.empty());
        when(capabilityRepository.findByCircleId(100L)).thenReturn(List.of());
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(2L);
        when(memberRepository.countByCircleIdAndStatusAndIsExternalTrue(100L, "ACTIVE")).thenReturn(0L);

        CircleResponse response = service.getCircleDetails(100L, outsider);

        assertFalse(response.getIsMember());
        assertNull(response.getCurrentUserRole());
        assertEquals("COMMUNITY_PUBLIC", response.getPrivacyType());
    }

    @Test
    @DisplayName("Hub bootstrap exposes rollout flags and readable/writable capabilities")
    void getHubBootstrap_exposesFlagsAndCapabilities() {
        HubBootstrapResponse bootstrap = service.getHubBootstrap(owner);

        assertTrue(bootstrap.getEnabled());
        assertTrue(bootstrap.getReadEnabled());
        assertTrue(bootstrap.getWriteEnabled());
        assertEquals(10L, bootstrap.getCommunityId());
        assertEquals("/api/v1/social", bootstrap.getCanonicalBasePath());
        assertEquals(9, bootstrap.getSupportedCapabilities().size());
        assertTrue(bootstrap.getReadableCapabilities().contains("KITTY_LEDGER"));
        assertTrue(bootstrap.getWritableCapabilities().contains("KITTY_LEDGER"));
        assertTrue(bootstrap.getLegacyFallbackAvailable());
    }

    @Test
    @DisplayName("Hub bootstrap reports disabled state for a community outside the allowlist")
    void getHubBootstrap_reportsDisabledForCommunityOutsideAllowlist() {
        SocialHubFeatureFlags scoped = new SocialHubFeatureFlags(true, "20", true, true, "", "");
        SocialHubAuthorizationService scopedAuth = new SocialHubAuthorizationService(
                circleRepository, memberRepository, capabilityRepository);
        SocialHubCircleService scopedService = new SocialHubCircleService(
                circleRepository, memberRepository, capabilityRepository,
                invitationRepository, joinRequestRepository, legacyMapRepository,
                scopedAuth, scoped, userRepository, kittyCycleRepository);

        HubBootstrapResponse bootstrap = scopedService.getHubBootstrap(owner);

        assertFalse(bootstrap.getEnabled());
        assertFalse(bootstrap.getReadEnabled());
        assertFalse(bootstrap.getWriteEnabled());
        assertTrue(bootstrap.getReadableCapabilities().isEmpty());
        assertTrue(bootstrap.getWritableCapabilities().isEmpty());
    }

    @Test
    @DisplayName("Circle responses expose the legacy source so clients can deep-link to existing screens")
    void getCircleDetails_includesLegacySourceReference() {
        circle.setPrivacyType("COMMUNITY_PUBLIC");
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 3L)).thenReturn(Optional.empty());
        when(capabilityRepository.findByCircleId(100L)).thenReturn(List.of());
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(2L);
        when(memberRepository.countByCircleIdAndStatusAndIsExternalTrue(100L, "ACTIVE")).thenReturn(0L);
        when(legacyMapRepository.findByCircleId(100L)).thenReturn(List.of(
                SocialCircleLegacyMap.builder()
                        .sourceSystem("KITTY_CIRCLE")
                        .sourceId(77L)
                        .circleId(100L)
                        .migratedAt(OffsetDateTime.now())
                        .migrationBatch("test")
                        .build()));

        CircleResponse response = service.getCircleDetails(100L, outsider);

        assertEquals("KITTY_CIRCLE", response.getLegacySourceSystem());
        assertEquals(77L, response.getLegacySourceId());
    }

    @Test
    @DisplayName("Capabilities cannot be changed by a regular member")
    void updateCapabilities_rejectsNonAdmin() {
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 2L))
                .thenReturn(Optional.of(member(100L, memberUser, "MEMBER", "ACTIVE")));

        UpdateCapabilitiesRequest request = UpdateCapabilitiesRequest.builder()
                .capabilities(Map.of("GAMES", true))
                .build();

        assertThrows(SecurityException.class, () -> service.updateCapabilities(100L, memberUser, request));
    }

    @Test
    @DisplayName("MEMBERSHIP capability cannot be disabled")
    void updateCapabilities_rejectsDisablingMembership() {
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));

        UpdateCapabilitiesRequest request = UpdateCapabilitiesRequest.builder()
                .capabilities(Map.of("MEMBERSHIP", false))
                .build();

        assertThrows(IllegalArgumentException.class, () -> service.updateCapabilities(100L, owner, request));
    }

    @Test
    @DisplayName("A social circle can enable kitty capabilities without creating a new circle")
    void updateCapabilities_enablesKittyLedgerOnSocialCircle() {
        circle.setCategoryCode("GENERAL_SOCIAL");
        SocialCircleCapability ledger = SocialCircleCapability.builder()
                .circleId(100L).capabilityCode("KITTY_LEDGER").enabled(false).build();

        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(capabilityRepository.findByCircleIdAndCapabilityCode(100L, "KITTY_LEDGER"))
                .thenReturn(Optional.of(ledger));
        when(capabilityRepository.save(any(SocialCircleCapability.class))).thenAnswer(inv -> inv.getArgument(0));
        when(capabilityRepository.findByCircleId(100L)).thenReturn(List.of(ledger));

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("financialMode", "RECORD_ONLY");
        UpdateCapabilitiesRequest request = UpdateCapabilitiesRequest.builder()
                .capabilities(Map.of("KITTY_LEDGER", true))
                .config(Map.of("KITTY_LEDGER", config))
                .build();

        List<CapabilityResponse> result = service.updateCapabilities(100L, owner, request);

        assertTrue(result.stream().anyMatch(c -> "KITTY_LEDGER".equals(c.getCapabilityCode()) && c.getEnabled()));
        assertTrue(ledger.getEnabled());
        assertEquals(1L, ledger.getEnabledByUserId());
        assertEquals("RECORD_ONLY", ledger.getConfigJson().get("financialMode"));
    }

    @Test
    @DisplayName("Invitations store only a SHA-256 token hash and return the raw token once")
    void inviteMember_hashesToken() {
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(userRepository.findById(2L)).thenReturn(Optional.of(memberUser));
        when(memberRepository.existsByCircleIdAndUser_IdAndStatus(100L, 2L, "ACTIVE")).thenReturn(false);
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(invitationRepository.findByCircleIdAndStatus(100L, "PENDING")).thenReturn(List.of());
        when(invitationRepository.save(any(SocialCircleInvitation.class))).thenAnswer(inv -> {
            SocialCircleInvitation i = inv.getArgument(0);
            i.setId(50L);
            return i;
        });

        InvitationCreatedResponse response = service.inviteMember(
                100L, owner, InvitationCreateRequest.builder().invitedUserId(2L).build());

        assertNotNull(response.getInviteToken());
        assertNotEquals(response.getInviteToken(), response.getInvitation().getId());
        ArgumentCaptor<SocialCircleInvitation> captor = ArgumentCaptor.forClass(SocialCircleInvitation.class);
        verify(invitationRepository).save(captor.capture());
        assertEquals(SocialHubCircleService.hashToken(response.getInviteToken()),
                captor.getValue().getTokenHash());
        assertNotEquals(response.getInviteToken(), captor.getValue().getTokenHash());
        assertNull(captor.getValue().getInvitedEmail());
    }

    @Test
    @DisplayName("External invitations are rejected when the circle disallows external members")
    void inviteMember_rejectsExternalWhenNotAllowed() {
        AppUser externalUser = user(7L, "External User", otherCommunity);
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(userRepository.findById(7L)).thenReturn(Optional.of(externalUser));

        assertThrows(IllegalStateException.class, () -> service.inviteMember(
                100L, owner, InvitationCreateRequest.builder().invitedUserId(7L).build()));
    }

    @Test
    @DisplayName("Invitation acceptance rejects a token bound to another user")
    void acceptInvitation_rejectsWrongUser() {
        SocialCircleInvitation invitation = SocialCircleInvitation.builder()
                .id(60L).circleId(100L).communityId(10L)
                .invitedUserId(2L).invitedByUserId(1L)
                .tokenHash(SocialHubCircleService.hashToken("raw-token"))
                .status("PENDING").expiresAt(OffsetDateTime.now().plusDays(1))
                .build();
        when(invitationRepository.findByTokenHash(SocialHubCircleService.hashToken("raw-token")))
                .thenReturn(Optional.of(invitation));

        assertThrows(SecurityException.class, () -> service.acceptInvitation("raw-token", outsider));
    }

    @Test
    @DisplayName("Bound invitation is accepted once and creates an active membership")
    void acceptInvitation_createsMembership() {
        SocialCircleInvitation invitation = SocialCircleInvitation.builder()
                .id(60L).circleId(100L).communityId(10L)
                .invitedUserId(2L).invitedByUserId(1L)
                .tokenHash(SocialHubCircleService.hashToken("raw-token"))
                .status("PENDING").expiresAt(OffsetDateTime.now().plusDays(1))
                .build();
        when(invitationRepository.findByTokenHash(SocialHubCircleService.hashToken("raw-token")))
                .thenReturn(Optional.of(invitation));
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 2L)).thenReturn(Optional.empty());
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(memberRepository.existsByCircleIdAndUser_IdAndStatus(100L, 2L, "ACTIVE")).thenReturn(false);
        when(memberRepository.save(any(SocialCircleMember.class))).thenAnswer(inv -> inv.getArgument(0));
        when(invitationRepository.save(any(SocialCircleInvitation.class))).thenAnswer(inv -> inv.getArgument(0));

        InvitationResponse response = service.acceptInvitation("raw-token", memberUser);

        assertEquals("ACCEPTED", response.getStatus());
        assertNotNull(response.getAcceptedAt());
        ArgumentCaptor<SocialCircleMember> captor = ArgumentCaptor.forClass(SocialCircleMember.class);
        verify(memberRepository).save(captor.capture());
        assertEquals("MEMBER", captor.getValue().getRoleCode());
        assertEquals("ACTIVE", captor.getValue().getStatus());
        assertFalse(captor.getValue().getIsExternal());
    }

    @Test
    @DisplayName("Sole owner leaving archives the circle")
    void leaveCircle_soleOwnerArchivesCircle() {
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(memberRepository.save(any(SocialCircleMember.class))).thenAnswer(inv -> inv.getArgument(0));
        when(circleRepository.save(any(SocialCircle.class))).thenAnswer(inv -> inv.getArgument(0));

        service.leaveCircle(100L, owner);

        assertEquals("ARCHIVED", circle.getStatus());
        assertNotNull(circle.getDeletedAt());
        ArgumentCaptor<SocialCircleMember> captor = ArgumentCaptor.forClass(SocialCircleMember.class);
        verify(memberRepository).save(captor.capture());
        assertEquals("LEFT", captor.getValue().getStatus());
    }

    @Test
    @DisplayName("Owner with other active members cannot leave without transferring ownership")
    void leaveCircle_ownerWithMembersMustTransfer() {
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(2L);

        assertThrows(SecurityException.class, () -> service.leaveCircle(100L, owner));
    }

    @Test
    @DisplayName("An admin cannot remove another admin")
    void removeMember_adminCannotRemoveAdmin() {
        AppUser adminActor = user(2L, "Admin Actor", community);
        AppUser adminTarget = user(5L, "Admin Target", community);
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 2L))
                .thenReturn(Optional.of(member(100L, adminActor, "ADMIN", "ACTIVE")));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 5L))
                .thenReturn(Optional.of(member(100L, adminTarget, "ADMIN", "ACTIVE")));

        assertThrows(SecurityException.class, () -> service.removeMember(100L, 5L, adminActor));
    }

    @Test
    @DisplayName("Join approvals fail when the circle is at member capacity")
    void approveJoinRequest_respectsCapacity() {
        circle.setMaxMembers(1);
        SocialCircleJoinRequest request = SocialCircleJoinRequest.builder()
                .id(70L).circleId(100L).communityId(10L).userId(2L)
                .status("PENDING").createdAt(OffsetDateTime.now()).build();
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(joinRequestRepository.findByIdAndCircleId(70L, 100L)).thenReturn(Optional.of(request));
        when(userRepository.findById(2L)).thenReturn(Optional.of(memberUser));
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(memberRepository.existsByCircleIdAndUser_IdAndStatus(100L, 2L, "ACTIVE")).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> service.approveJoinRequest(100L, 70L, owner));
    }

    @Test
    @DisplayName("Circle analytics requires the ANALYTICS capability to be enabled")
    void getCircleAnalytics_requiresAnalyticsCapability() {
        SocialCircleCapability analytics = SocialCircleCapability.builder()
                .circleId(100L).capabilityCode("ANALYTICS").enabled(false).build();
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(capabilityRepository.findByCircleIdAndCapabilityCode(100L, "ANALYTICS"))
                .thenReturn(Optional.of(analytics));

        assertThrows(IllegalStateException.class, () -> service.getCircleAnalytics(100L, owner));
    }

    @Test
    @DisplayName("Dashboard aggregates counts scoped to the caller community")
    void getDashboard_returnsScopedCounts() {
        when(circleRepository.countMyCircles(1L, 10L)).thenReturn(2L);
        when(circleRepository.countDiscoverable(10L, 1L)).thenReturn(3L);
        when(invitationRepository.findByInvitedUserIdAndStatus(1L, "PENDING")).thenReturn(List.of());
        when(invitationRepository.findByInvitedPhoneAndStatus(anyString(), anyString())).thenReturn(List.of());
        when(invitationRepository.findByInvitedEmailIgnoreCaseAndStatus(anyString(), anyString())).thenReturn(List.of());
        when(memberRepository.findByUser_IdAndStatusAndRoleCodeIn(anyLong(), eq("ACTIVE"), anyCollection()))
                .thenReturn(List.of());
        when(memberRepository.findByUser_IdAndStatus(1L, "ACTIVE")).thenReturn(List.of());

        DashboardResponse response = service.getDashboard(owner);

        assertEquals(10L, response.getCommunityId());
        assertEquals(2L, response.getTotalMyCircles());
        assertEquals(3L, response.getDiscoverableCircles());
        assertEquals(0L, response.getPendingInvitations());
        assertEquals(0L, response.getPendingJoinRequestsForMyCircles());
        assertEquals(0L, response.getActiveKittyCycles());
        assertNotNull(response.getGeneratedAt());
    }

    @Test
    @DisplayName("Feature flag allowlists can keep a community disabled")
    void featureFlags_canExcludeCommunity() {
        SocialHubFeatureFlags scoped = new SocialHubFeatureFlags(true, "20", true, true, "", "");
        SocialHubAuthorizationService scopedAuth = new SocialHubAuthorizationService(
                circleRepository, memberRepository, capabilityRepository);
        SocialHubCircleService scopedService = new SocialHubCircleService(
                circleRepository, memberRepository, capabilityRepository,
                invitationRepository, joinRequestRepository, legacyMapRepository,
                scopedAuth, scoped, userRepository, kittyCycleRepository);

        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        circle.setPrivacyType("COMMUNITY_PUBLIC");
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L)).thenReturn(Optional.empty());

        org.springframework.web.server.ResponseStatusException ex = assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> scopedService.getCircleDetails(100L, owner));
        assertEquals(404, ex.getStatusCode().value());
    }

    @Test
    @DisplayName("Compatibility my-circles query filters by legacy source and viewer community")
    void getMyCirclesByLegacySource_usesSourceAndCommunityScope() {
        Pageable pageable = PageRequest.of(0, 20);
        SocialCircleLegacyMap map = SocialCircleLegacyMap.builder()
                .sourceSystem("KITTY_CIRCLE").sourceId(77L).circleId(100L)
                .migratedAt(OffsetDateTime.now()).migrationBatch("TEST").build();
        when(circleRepository.findMyCirclesByLegacySource(1L, 10L, "KITTY_CIRCLE", pageable))
                .thenReturn(new PageImpl<>(List.of(circle), pageable, 1));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(capabilityRepository.findByCircleId(100L)).thenReturn(List.of());
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(memberRepository.countByCircleIdAndStatusAndIsExternalTrue(100L, "ACTIVE")).thenReturn(0L);
        when(legacyMapRepository.findByCircleId(100L)).thenReturn(List.of(map));

        Page<CircleResponse> response = service.getMyCirclesByLegacySource(owner, "kitty_circle", pageable);

        assertEquals(1, response.getTotalElements());
        assertEquals(100L, response.getContent().get(0).getId());
        assertEquals(77L, response.getContent().get(0).getLegacySourceId());
        assertEquals("KITTY_CIRCLE", response.getContent().get(0).getLegacySourceSystem());
        verify(circleRepository).findMyCirclesByLegacySource(1L, 10L, "KITTY_CIRCLE", pageable);
    }

    @Test
    @DisplayName("Compatibility discover query normalizes source/category and scopes to viewer community")
    void discoverCirclesByLegacySource_usesSourceCategoryAndCommunityScope() {
        Pageable pageable = PageRequest.of(0, 20);
        circle.setPrivacyType("COMMUNITY_PUBLIC");
        SocialCircleLegacyMap map = SocialCircleLegacyMap.builder()
                .sourceSystem("SOCIAL_GROUP").sourceId(55L).circleId(100L)
                .migratedAt(OffsetDateTime.now()).migrationBatch("TEST").build();
        when(circleRepository.discoverByLegacySource("SOCIAL_GROUP", 10L, 1L, "INTEREST", pageable))
                .thenReturn(new PageImpl<>(List.of(circle), pageable, 1));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(capabilityRepository.findByCircleId(100L)).thenReturn(List.of());
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(memberRepository.countByCircleIdAndStatusAndIsExternalTrue(100L, "ACTIVE")).thenReturn(0L);
        when(legacyMapRepository.findByCircleId(100L)).thenReturn(List.of(map));

        Page<CircleResponse> response = service.discoverCirclesByLegacySource(
                owner, "social_group", " interest ", pageable);

        assertEquals(100L, response.getContent().get(0).getId());
        assertEquals(55L, response.getContent().get(0).getLegacySourceId());
        verify(circleRepository).discoverByLegacySource("SOCIAL_GROUP", 10L, 1L, "INTEREST", pageable);
    }

    @Test
    @DisplayName("Compatibility detail lookup resolves legacy source mapping and enforces privacy")
    void getCircleDetailsByLegacySource_resolvesMappingAndEnforcesPrivacy() {
        SocialCircleLegacyMap map = SocialCircleLegacyMap.builder()
                .sourceSystem("KITTY_CIRCLE").sourceId(77L).circleId(100L)
                .migratedAt(OffsetDateTime.now()).migrationBatch("TEST").build();
        when(legacyMapRepository.findBySourceSystemAndSourceId("KITTY_CIRCLE", 77L))
                .thenReturn(Optional.of(map));
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 1L))
                .thenReturn(Optional.of(member(100L, owner, "OWNER", "ACTIVE")));
        when(capabilityRepository.findByCircleId(100L)).thenReturn(List.of());
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(memberRepository.countByCircleIdAndStatusAndIsExternalTrue(100L, "ACTIVE")).thenReturn(0L);
        when(legacyMapRepository.findByCircleId(100L)).thenReturn(List.of(map));

        CircleResponse response = service.getCircleDetailsByLegacySource(owner, "kitty_circle", 77L);

        assertEquals(100L, response.getId());
        assertEquals(77L, response.getLegacySourceId());
        assertEquals("KITTY_CIRCLE", response.getLegacySourceSystem());
    }

    @Test
    @DisplayName("Compatibility detail lookup denies private circle to non-member through mapping")
    void getCircleDetailsByLegacySource_deniesPrivateNonMember() {
        SocialCircleLegacyMap map = SocialCircleLegacyMap.builder()
                .sourceSystem("KITTY_CIRCLE").sourceId(77L).circleId(100L)
                .migratedAt(OffsetDateTime.now()).migrationBatch("TEST").build();
        when(legacyMapRepository.findBySourceSystemAndSourceId("KITTY_CIRCLE", 77L))
                .thenReturn(Optional.of(map));
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 3L)).thenReturn(Optional.empty());

        assertThrows(SecurityException.class,
                () -> service.getCircleDetailsByLegacySource(outsider, "KITTY_CIRCLE", 77L));
    }

    @Test
    @DisplayName("Compatibility detail lookup fails closed when no legacy mapping exists")
    void getCircleDetailsByLegacySource_missingMappingNotFound() {
        when(legacyMapRepository.findBySourceSystemAndSourceId("SOCIAL_GROUP", 88L))
                .thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> service.getCircleDetailsByLegacySource(owner, "SOCIAL_GROUP", 88L));
    }

    @Test
    @DisplayName("Legacy source resolution rejects unsupported source systems")
    void resolveLegacyCircleId_rejectsUnsupportedSource() {
        assertThrows(IllegalArgumentException.class,
                () -> service.resolveLegacyCircleId("UNKNOWN_SOURCE", 1L));
        assertThrows(IllegalArgumentException.class,
                () -> service.resolveLegacyCircleId("KITTY_CIRCLE", null));
    }

    @Test
    @DisplayName("Standalone user without a community can list and accept external invitations")
    void externalUserWithoutCommunity_canListAndAcceptInvitation() {
        circle.setAllowExternalMembers(true);
        circle.setMaxExternalMembers(5);
        AppUser externalUser = user(88L, "Outside Guest", null);
        externalUser.setEmail("guest@outside.test");

        SocialCircleInvitation invitation = SocialCircleInvitation.builder()
                .id(77L).circleId(100L).communityId(10L)
                .invitedEmail("guest@outside.test").invitedByUserId(1L)
                .tokenHash(SocialHubCircleService.hashToken("ext-token"))
                .status("PENDING").expiresAt(OffsetDateTime.now().plusDays(2))
                .build();

        when(invitationRepository.findByInvitedUserIdAndStatus(88L, "PENDING")).thenReturn(List.of());
        when(invitationRepository.findByInvitedEmailIgnoreCaseAndStatus("guest@outside.test", "PENDING"))
                .thenReturn(List.of(invitation));
        when(circleRepository.findById(100L)).thenReturn(Optional.of(circle));
        when(circleRepository.findByIdAndDeletedAtIsNull(100L)).thenReturn(Optional.of(circle));
        when(invitationRepository.findByTokenHash(SocialHubCircleService.hashToken("ext-token")))
                .thenReturn(Optional.of(invitation));
        when(memberRepository.countByCircleIdAndStatusAndIsExternalTrue(100L, "ACTIVE")).thenReturn(0L);
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(1L);
        when(memberRepository.existsByCircleIdAndUser_IdAndStatus(100L, 88L, "ACTIVE")).thenReturn(false);
        when(memberRepository.findByCircleIdAndUser_Id(100L, 88L)).thenReturn(Optional.empty());
        when(memberRepository.save(any(SocialCircleMember.class))).thenAnswer(inv -> inv.getArgument(0));
        when(invitationRepository.save(any(SocialCircleInvitation.class))).thenAnswer(inv -> inv.getArgument(0));

        List<InvitationResponse> listed = service.listMyInvitations(externalUser);
        assertEquals(1, listed.size());
        assertEquals(77L, listed.get(0).getId());

        InvitationResponse accepted = service.acceptInvitation("ext-token", externalUser);
        assertEquals("ACCEPTED", accepted.getStatus());

        ArgumentCaptor<SocialCircleMember> captor = ArgumentCaptor.forClass(SocialCircleMember.class);
        verify(memberRepository).save(captor.capture());
        assertTrue(captor.getValue().getIsExternal());
        assertEquals(10L, captor.getValue().getCommunityId());
    }

    @Test
    @DisplayName("Standalone user without a community can discover only external-allowed open circles")
    void externalUserWithoutCommunity_canDiscoverOpenExternalCircles() {
        circle.setPrivacyType("COMMUNITY_PUBLIC");
        circle.setAllowExternalMembers(true);
        AppUser externalUser = user(88L, "Outside Guest", null);
        Pageable pageable = PageRequest.of(0, 10);

        when(circleRepository.discoverExternalOpen(null, null, null, pageable))
                .thenReturn(new PageImpl<>(List.of(circle), pageable, 1));
        when(memberRepository.findByCircleIdAndUser_Id(100L, 88L)).thenReturn(Optional.empty());
        when(capabilityRepository.findByCircleId(100L)).thenReturn(List.of());
        when(memberRepository.countByCircleIdAndStatus(100L, "ACTIVE")).thenReturn(2L);
        when(memberRepository.countByCircleIdAndStatusAndIsExternalTrue(100L, "ACTIVE")).thenReturn(0L);

        Page<CircleResponse> page = service.discoverCircles(externalUser, null, null, null, null, pageable);

        assertEquals(1, page.getTotalElements());
        assertEquals(100L, page.getContent().get(0).getId());
        verify(circleRepository).discoverExternalOpen(null, null, null, pageable);
    }

    private static boolean capabilityEnabled(CircleResponse response, String code) {
        return response.getCapabilities().stream()
                .anyMatch(c -> code.equals(c.getCapabilityCode()) && Boolean.TRUE.equals(c.getEnabled()));
    }

    private static AppUser user(Long id, String name, Community community) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName(name);
        user.setCommunity(community);
        return user;
    }

    private static SocialCircleMember member(Long circleId, AppUser user, String role, String status) {
        return SocialCircleMember.builder()
                .id(user.getId())
                .circleId(circleId)
                .communityId(user.getCommunity() != null ? user.getCommunity().getId() : null)
                .user(user)
                .roleCode(role)
                .status(status)
                .isExternal(false)
                .build();
    }
}
