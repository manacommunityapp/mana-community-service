package com.manacommunity.api.unit.config;

import com.manacommunity.api.privacy.UserPrivacySettingsService;
import com.manacommunity.api.privacy.dto.UserPrivacySettingsDto;
import com.manacommunity.api.privacy.PiiMaskingService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.user.service.MenuRolePermissionService;
import com.manacommunity.api.user.controller.UserController;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.model.Community;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("The members list does not work harder per member")
class CommunityDirectoryLoadTest {

    @Mock LoggedInUserService loggedInUserService;
    @Mock AppUserRepository appUserRepo;
    @Mock UserPrivacySettingsService userPrivacySettingsService;
    @Mock PiiMaskingService piiMaskingService;
    @Mock RolePermissionService rolePermissionService;
    @Mock CommunityModuleService communityModuleService;
    @Mock MenuRolePermissionService menuRolePermissionService;
    @InjectMocks UserController controller;

    @Test
    void aResidentsListReadsPrivacyOnceAndOnlyTheirOwnAccess() {
        Community community = new Community();
        community.setId(7L);
        List<AppUser> members = LongStream.rangeClosed(1, 200)
                .mapToObj(id -> AppUser.builder().id(id).fullName("Member " + id).role("RESIDENT")
                        .email("m" + id + "@example.test").phone("0000" + id).community(community).build())
                .toList();
        AppUser me = members.get(0);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(me);
        when(appUserRepo.findByCommunityId(7L)).thenReturn(members);
        // Like the real lookup, answer for everyone asked about.
        when(userPrivacySettingsService.getSettingsFor(anyCollection())).thenAnswer(call ->
                call.<java.util.Collection<Long>>getArgument(0).stream().collect(java.util.stream.Collectors.toMap(
                        id -> id,
                        id -> UserPrivacySettingsDto.builder().showPhoneToNeighbours(id == 2L).showEmailToNeighbours(false).build())));

        var body = controller.getCommunityUsers(7L, org.mockito.Mockito.mock(UserPrincipal.class)).getBody();

        assertThat(body).hasSize(200);
        verify(userPrivacySettingsService, times(1)).getSettingsFor(anyCollection());
        verify(rolePermissionService, times(1)).getEffectivePermissionsForUser(any());
        verify(userPrivacySettingsService, never()).getSettings(3L);
        assertThat(body.get(1).getPhone()).isEqualTo("00002");
        assertThat(body.get(1).getPermissions()).isEmpty();
    }
}
