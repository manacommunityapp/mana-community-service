package com.manacommunity.api.unit.service;

import com.manacommunity.api.community.join.CommunityJoinRequest;
import com.manacommunity.api.community.join.CommunityJoinRequestRepository;
import com.manacommunity.api.community.join.CommunityJoinService;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.UserSocietyRoleRepository;
import com.manacommunity.api.service.SocietyRoleSwitchService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Joining a society by invite code needs that society's admin")
class CommunityJoinServiceTest {

    private final CommunityJoinRequestRepository requests = mock(CommunityJoinRequestRepository.class);
    private final CommunityRepository communities = mock(CommunityRepository.class);
    private final UserSocietyRoleRepository roles = mock(UserSocietyRoleRepository.class);
    private final SocietyRoleSwitchService roleService = mock(SocietyRoleSwitchService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final CommunityJoinService service = new CommunityJoinService(requests, communities, roles, roleService, users);

    private final Community home = Community.builder().id(1L).name("Green Meadows").build();
    private final Community target = Community.builder().id(2L).name("Lake View").build();
    private final AppUser joiner = AppUser.builder().id(10L).fullName("Asha").community(home).build();

    @Test
    void requestThenApprove() {
        when(communities.findByInviteCode("LAKE22")).thenReturn(Optional.of(target));
        when(communities.findById(2L)).thenReturn(Optional.of(target));
        when(roles.findByUserIdAndActiveTrue(10L)).thenReturn(List.of());
        when(requests.findByCommunityIdAndUserIdAndStatus(2L, 10L, "PENDING")).thenReturn(Optional.empty());
        when(requests.saveAndFlush(any())).thenAnswer(i -> { CommunityJoinRequest r = i.getArgument(0); r.setId(5L); return r; });
        when(requests.save(any())).thenAnswer(i -> i.getArgument(0));

        var req = service.request(joiner, new CommunityJoinService.JoinRequest(" LAKE22 ", "302", "B", null));
        assertThat(req.status()).isEqualTo("PENDING");
        assertThat(req.communityName()).isEqualTo("Lake View");
        verifyNoInteractions(roleService);

        assertThatThrownBy(() -> service.request(joiner, new CommunityJoinService.JoinRequest("LAKE22", " ", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.request(joiner, new CommunityJoinService.JoinRequest("NOPE", "1", null, null)))
                .isInstanceOf(IllegalArgumentException.class);

        CommunityJoinRequest stored = CommunityJoinRequest.builder().id(5L).communityId(2L).userId(10L).flatNo("302").block("B").build();
        when(requests.findById(5L)).thenReturn(Optional.of(stored));
        when(users.findById(10L)).thenReturn(Optional.of(joiner));
        AppUser admin = AppUser.builder().id(99L).build();

        // An admin of another society cannot answer it.
        assertThatThrownBy(() -> service.approve(admin, 1L, 5L)).isInstanceOf(ResourceNotFoundException.class);

        var done = service.approve(admin, 2L, 5L);
        assertThat(done.status()).isEqualTo("APPROVED");
        verify(roleService).addSocietyRole(10L, 2L, "RESIDENT", "B-302");
        assertThatThrownBy(() -> service.reject(admin, 2L, 5L, "x")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void alreadyMember() {
        when(communities.findByInviteCode("GREEN1")).thenReturn(Optional.of(home));
        assertThatThrownBy(() -> service.request(joiner, new CommunityJoinService.JoinRequest("GREEN1", "1", null, null)))
                .isInstanceOf(IllegalStateException.class);
    }
}
