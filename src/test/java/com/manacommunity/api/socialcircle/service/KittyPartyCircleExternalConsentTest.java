package com.manacommunity.api.socialcircle.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.socialcircle.dto.KittyPartyCircleDtos.InviteRequest;
import com.manacommunity.api.socialcircle.entity.KittyPartyCircle;
import com.manacommunity.api.socialcircle.entity.KittyPartyInvitation;
import com.manacommunity.api.socialcircle.entity.KittyPartyMember;
import com.manacommunity.api.socialcircle.repository.KittyPartyCircleRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyInvitationRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyJoinRequestRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyMemberRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("KittyPartyCircleService external guest consent tests")
class KittyPartyCircleExternalConsentTest {

    @Mock private KittyPartyCircleRepository circleRepository;
    @Mock private KittyPartyMemberRepository memberRepository;
    @Mock private KittyPartyInvitationRepository invitationRepository;
    @Mock private KittyPartyJoinRequestRepository joinRequestRepository;
    @Mock private AppUserRepository userRepository;
    @Mock private CommunityRepository communityRepository;
    @Mock private KittyPartyAuthorizationService authorizationService;

    private KittyPartyCircleService service;
    private Community hostCommunity;
    private AppUser inviter;
    private KittyPartyCircle circle;

    @BeforeEach
    void setUp() {
        service = new KittyPartyCircleService(
                circleRepository,
                memberRepository,
                invitationRepository,
                joinRequestRepository,
                userRepository,
                communityRepository,
                authorizationService
        );
        hostCommunity = new Community();
        hostCommunity.setId(10L);
        hostCommunity.setName("Host Society");

        inviter = new AppUser();
        inviter.setId(1L);
        inviter.setFullName("Host Organizer");
        inviter.setCommunity(hostCommunity);

        circle = KittyPartyCircle.builder()
                .id(50L)
                .community(hostCommunity)
                .circleName("Rose Kitty")
                .allowExternalMembers(true)
                .maxExternalMembers(5)
                .status("ACTIVE")
                .createdBy(inviter)
                .build();
    }

    @Test
    @DisplayName("Unregistered external invite does NOT create a shadow host-community AppUser")
    void inviteUnregisteredExternalFriend_doesNotProvisionShadowUser() {
        when(circleRepository.findByIdAndDeletedAtIsNull(50L)).thenReturn(Optional.of(circle));
        when(memberRepository.countByCircleIdAndIsExternalTrueAndMembershipStatus(50L, "ACTIVE")).thenReturn(0L);
        when(userRepository.findByPhone("9999988888")).thenReturn(Optional.empty());
        when(invitationRepository.save(any(KittyPartyInvitation.class))).thenAnswer(inv -> inv.getArgument(0));

        InviteRequest req = new InviteRequest();
        req.setIsExternal(true);
        req.setInvitedPhone("9999988888");
        req.setInvitedFullName("Outside Friend");

        String token = service.inviteMember(50L, inviter, req);
        assertNotNull(token);
        verify(userRepository, never()).save(any(AppUser.class));
        verify(memberRepository, never()).save(any(KittyPartyMember.class));
    }

    @Test
    @DisplayName("Registered external invite stays INVITED until the invitee explicitly accepts")
    void inviteExistingExternalUser_queuesInvitedUntilAccepted() {
        AppUser external = new AppUser();
        external.setId(77L);
        external.setPhone("9999977777");
        external.setCommunity(null);

        when(circleRepository.findByIdAndDeletedAtIsNull(50L)).thenReturn(Optional.of(circle));
        when(memberRepository.countByCircleIdAndIsExternalTrueAndMembershipStatus(50L, "ACTIVE")).thenReturn(0L);
        when(userRepository.findById(77L)).thenReturn(Optional.of(external));
        when(memberRepository.findByCircleIdAndUserId(50L, 77L)).thenReturn(Optional.empty());
        when(memberRepository.save(any(KittyPartyMember.class))).thenAnswer(inv -> inv.getArgument(0));
        when(invitationRepository.save(any(KittyPartyInvitation.class))).thenAnswer(inv -> inv.getArgument(0));

        InviteRequest req = new InviteRequest();
        req.setIsExternal(true);
        req.setInvitedUserId(77L);

        service.inviteMember(50L, inviter, req);

        ArgumentCaptor<KittyPartyMember> captor = ArgumentCaptor.forClass(KittyPartyMember.class);
        verify(memberRepository).save(captor.capture());
        assertEquals("INVITED", captor.getValue().getMembershipStatus());
        assertTrue(captor.getValue().getIsExternal());
        assertNull(external.getCommunity());
    }

    @Test
    @DisplayName("Accepting external Kitty invite activates membership as external without mutating user.community")
    void acceptInvitation_activatesExternalMemberSafely() {
        AppUser external = new AppUser();
        external.setId(77L);
        external.setPhone("9999977777");
        external.setCommunity(null);

        KittyPartyInvitation invitation = KittyPartyInvitation.builder()
                .id(12L)
                .circle(circle)
                .invitedUser(external)
                .invitedPhone("9999977777")
                .inviteTokenHash("plain-legacy-token")
                .status("PENDING")
                .expiresAt(LocalDateTime.now().plusDays(1))
                .createdBy(inviter)
                .build();

        when(invitationRepository.findByInviteTokenHash(anyString()))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(invitation));
        when(memberRepository.countByCircleIdAndIsExternalTrueAndMembershipStatus(50L, "ACTIVE")).thenReturn(0L);
        when(memberRepository.findByCircleIdAndUserId(50L, 77L)).thenReturn(Optional.empty());
        when(invitationRepository.save(any(KittyPartyInvitation.class))).thenAnswer(inv -> inv.getArgument(0));
        when(memberRepository.save(any(KittyPartyMember.class))).thenAnswer(inv -> inv.getArgument(0));

        service.acceptInvitation("plain-legacy-token", external);

        ArgumentCaptor<KittyPartyMember> captor = ArgumentCaptor.forClass(KittyPartyMember.class);
        verify(memberRepository).save(captor.capture());
        assertEquals("ACTIVE", captor.getValue().getMembershipStatus());
        assertTrue(captor.getValue().getIsExternal());
        assertEquals(10L, captor.getValue().getCommunity().getId());
        assertNull(external.getCommunity());
    }
}
