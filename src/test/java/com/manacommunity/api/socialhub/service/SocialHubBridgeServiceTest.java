package com.manacommunity.api.socialhub.service;

import com.manacommunity.api.model.Community;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Social Hub Bridge Provisioning Test")
class SocialHubBridgeServiceTest {

    @Mock private SocialCircleLegacyMapRepository legacyMapRepository;
    @Mock private SocialCircleMemberRepository hubMemberRepository;
    @Mock private KittyPartyCircleRepository kittyCircleRepository;
    @Mock private KittyPartyMemberRepository kittyMemberRepository;
    @Mock private SocialGroupRepository socialGroupRepository;
    @Mock private SocialGroupMemberRepository socialGroupMemberRepository;

    @InjectMocks
    private SocialHubBridgeService bridgeService;

    @Test
    @DisplayName("Provisions both KittyPartyCircle and SocialGroup bridges and syncs active members")
    void ensureBridges_provisionsMissingLegacyBridgesAndSyncsMembers() {
        Community community = new Community();
        community.setId(10L);

        AppUser owner = new AppUser();
        owner.setId(1L);
        owner.setCommunity(community);

        SocialCircle circle = SocialCircle.builder()
                .id(101L)
                .community(community)
                .name("Cyber Queens")
                .categoryCode("KITTY_PARTY")
                .privacyType("PRIVATE")
                .createdBy(owner)
                .build();

        SocialCircleMember member = SocialCircleMember.builder()
                .id(55L)
                .circleId(101L)
                .communityId(10L)
                .user(owner)
                .roleCode("OWNER")
                .status("ACTIVE")
                .build();

        when(kittyCircleRepository.save(any(KittyPartyCircle.class))).thenAnswer(inv -> {
            KittyPartyCircle c = inv.getArgument(0);
            c.setId(201L);
            return c;
        });
        when(socialGroupRepository.save(any(SocialGroup.class))).thenAnswer(inv -> {
            SocialGroup g = inv.getArgument(0);
            g.setId(301L);
            return g;
        });
        when(legacyMapRepository.findByCircleId(101L))
                .thenReturn(List.of())
                .thenReturn(List.of(
                        SocialCircleLegacyMap.builder().sourceSystem("KITTY_CIRCLE").sourceId(201L).circleId(101L).build(),
                        SocialCircleLegacyMap.builder().sourceSystem("SOCIAL_GROUP").sourceId(301L).circleId(101L).build()
                ));
        when(hubMemberRepository.countByCircleIdAndStatus(101L, "ACTIVE")).thenReturn(1L);
        when(hubMemberRepository.findByCircleId(101L)).thenReturn(List.of(member));
        when(kittyCircleRepository.findById(201L)).thenReturn(Optional.of(KittyPartyCircle.builder().id(201L).community(community).build()));
        when(socialGroupRepository.findById(301L)).thenReturn(Optional.of(SocialGroup.builder().id(301L).communityId(10L).build()));
        when(kittyMemberRepository.findByCircleIdAndUserId(201L, 1L)).thenReturn(Optional.empty());
        when(socialGroupMemberRepository.findByGroupIdAndUserId(301L, 1L)).thenReturn(Optional.empty());
        when(socialGroupMemberRepository.findByGroupId(301L)).thenReturn(List.of(SocialGroupMember.builder().groupId(301L).userId(1L).role("ADMIN").build()));

        bridgeService.ensureBridges(circle, owner, Set.of("MEMBERSHIP", "CHAT", "KITTY_LEDGER", "GAMES"));

        verify(kittyCircleRepository).save(any(KittyPartyCircle.class));
        verify(socialGroupRepository, times(2)).save(any(SocialGroup.class));
        verify(legacyMapRepository, times(2)).save(any(SocialCircleLegacyMap.class));
        verify(kittyMemberRepository).save(any(KittyPartyMember.class));
        verify(socialGroupMemberRepository).save(any(SocialGroupMember.class));
    }
}
