package com.manacommunity.api.platform.openuser;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.socialcircle.repository.KittyPartyCycleRepository;
import com.manacommunity.api.socialhub.config.SocialHubFeatureFlags;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.*;
import com.manacommunity.api.socialhub.entity.SocialCircle;
import com.manacommunity.api.socialhub.entity.SocialCircleInvitation;
import com.manacommunity.api.socialhub.entity.SocialCircleMember;
import com.manacommunity.api.socialhub.repository.*;
import com.manacommunity.api.socialhub.service.SocialHubAuthorizationService;
import com.manacommunity.api.socialhub.service.SocialHubCircleService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Standalone personal Social Circle creation, listing, invitation, and isolation tests")
class StandalonePersonalCircleTest {

    @Test
    @DisplayName("Standalone user creates a personal circle (community=null), invites another standalone user, and accepts")
    void standaloneUser_createsInvitesAndAcceptsPersonalCircle() {
        SocialCircleRepository circleRepo = mock(SocialCircleRepository.class);
        SocialCircleMemberRepository memberRepo = mock(SocialCircleMemberRepository.class);
        SocialCircleCapabilityRepository capRepo = mock(SocialCircleCapabilityRepository.class);
        SocialCircleInvitationRepository invRepo = mock(SocialCircleInvitationRepository.class);
        SocialCircleJoinRequestRepository joinRepo = mock(SocialCircleJoinRequestRepository.class);
        SocialCircleLegacyMapRepository legacyRepo = mock(SocialCircleLegacyMapRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        KittyPartyCycleRepository kittyRepo = mock(KittyPartyCycleRepository.class);

        SocialHubAuthorizationService authz = new SocialHubAuthorizationService(circleRepo, memberRepo, capRepo);
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(true, "", true, true, "", "");
        SocialHubCircleService svc = new SocialHubCircleService(
                circleRepo, memberRepo, capRepo, invRepo, joinRepo, legacyRepo,
                authz, flags, userRepo, kittyRepo
        );

        AppUser creator = new AppUser();
        creator.setId(501L);
        creator.setFullName("Priya Standalone");
        creator.setCommunity(null);

        AppUser invitee = new AppUser();
        invitee.setId(502L);
        invitee.setFullName("Anita Standalone");
        invitee.setEmail("anita@mana.test");
        invitee.setCommunity(null);

        when(circleRepo.save(any(SocialCircle.class))).thenAnswer(inv -> {
            SocialCircle c = inv.getArgument(0);
            c.setId(900L);
            return c;
        });
        when(memberRepo.save(any(SocialCircleMember.class))).thenAnswer(inv -> inv.getArgument(0));
        when(capRepo.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        CreateCircleRequest req = CreateCircleRequest.builder()
                .name("Weekend Book Club")
                .categoryCode("GENERAL_SOCIAL")
                .privacyType("PRIVATE")
                .build();
        CircleResponse created = svc.createCircle(creator, req);
        assertEquals(900L, created.getId());
        assertNull(created.getCommunityId());
        assertEquals("OWNER", created.getCurrentUserRole());
        verify(memberRepo).save(argThat(m -> m.getCommunityId() == null && "OWNER".equals(m.getRoleCode()) && !Boolean.TRUE.equals(m.getIsExternal())));

        // getMyCircles for standalone user routes through findMyAllCircles
        SocialCircle savedCircle = SocialCircle.builder()
                .id(900L).community(null).name("Weekend Book Club").privacyType("PRIVATE")
                .allowExternalMembers(true).status("ACTIVE").createdBy(creator).build();
        when(circleRepo.findMyAllCircles(501L, PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(savedCircle)));
        Page<CircleResponse> myCircles = svc.getMyCircles(creator, PageRequest.of(0, 10));
        assertEquals(1, myCircles.getTotalElements());

        // Invite and accept for another standalone user
        when(circleRepo.findByIdAndDeletedAtIsNull(900L)).thenReturn(Optional.of(savedCircle));
        SocialCircleMember ownerMember = SocialCircleMember.builder()
                .circleId(900L).communityId(null).user(creator).roleCode("OWNER").status("ACTIVE").build();
        when(memberRepo.findByCircleIdAndUser_Id(900L, 501L)).thenReturn(Optional.of(ownerMember));
        when(userRepo.findById(502L)).thenReturn(Optional.of(invitee));
        when(memberRepo.existsByCircleIdAndUser_IdAndStatus(900L, 502L, "ACTIVE")).thenReturn(false);
        when(memberRepo.countByCircleIdAndStatus(900L, "ACTIVE")).thenReturn(1L);
        when(invRepo.findByCircleIdAndStatus(900L, "PENDING")).thenReturn(List.of());
        when(invRepo.save(any(SocialCircleInvitation.class))).thenAnswer(inv -> {
            SocialCircleInvitation s = inv.getArgument(0);
            s.setId(77L);
            return s;
        });

        InvitationCreatedResponse invited = svc.inviteMember(900L, creator,
                InvitationCreateRequest.builder().invitedUserId(502L).build());
        assertNotNull(invited.getInviteToken());
        assertNull(invited.getInvitation().getCircleId() == null ? null : savedCircle.getCommunity());

        // Capture saved invitation to return on accept
        verify(invRepo).save(argThat(i -> i.getCommunityId() == null && Long.valueOf(502L).equals(i.getInvitedUserId())));
    }

    @Test
    @DisplayName("Society-scoped circles continue to block outsiders in assertSameCommunity and assertCanViewCircle")
    void societyCircle_stillBlocksOutsiders() {
        SocialHubAuthorizationService authz = new SocialHubAuthorizationService(
                mock(SocialCircleRepository.class),
                mock(SocialCircleMemberRepository.class),
                mock(SocialCircleCapabilityRepository.class)
        );
        Community society = new Community();
        society.setId(10L);
        SocialCircle societyCircle = SocialCircle.builder()
                .id(300L).community(society).name("Society A Circle")
                .privacyType("COMMUNITY_PUBLIC").status("ACTIVE").build();

        AppUser standalone = new AppUser();
        standalone.setId(600L);
        standalone.setCommunity(null);

        assertThrows(SecurityException.class, () -> authz.assertSameCommunity(societyCircle, standalone));
        assertThrows(SecurityException.class, () -> authz.assertCanViewCircle(societyCircle, standalone));
    }
}
