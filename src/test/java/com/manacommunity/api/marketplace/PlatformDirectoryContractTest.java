package com.manacommunity.api.marketplace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.controller.CommunityController;
import com.manacommunity.api.controller.OrganizationController;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.OrganizationRepository;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.CommunityService;
import com.manacommunity.api.service.impl.CommunityServiceImpl;
import com.manacommunity.api.user.controller.UserController;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlatformDirectoryContractTest {
    @Mock AppUserRepository users;
    @Mock CommunityService communities;
    @Mock OrganizationRepository organizations;
    @Mock CommunityRepository communityRepository;
    @Mock CommunityModuleService modules;
    @InjectMocks UserController userController;
    @InjectMocks CommunityController communityController;
    @InjectMocks CommunityServiceImpl communityService;

    private static <T> T secured(T target) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        @SuppressWarnings("unchecked") T proxy = (T) factory.getProxy();
        return proxy;
    }

    private void asRole(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "test-user", "unused", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @AfterEach void clearIdentity() { SecurityContextHolder.clearContext(); }

    @Test
    void platformDirectoriesRejectCommunityAdminsAndResidents() {
        var userApi = secured(userController);
        var communityApi = secured(communityController);
        var organizationApi = secured(new OrganizationController(organizations, communityRepository));
        for (String role : List.of("MEMBER", "ADMIN", "COMMUNITY_ADMIN")) {
            asRole(role);
            assertThatThrownBy(() -> userApi.getPlatformUserSummary(0, 50)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(communityApi::getPlatformCommunities).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(organizationApi::listPlatformOrganizationSummaries).isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(users, communities, organizations, communityRepository);
    }

    @Test
    void platformUserProjectionIsBoundedAndOmitsPrivateProfileFields() throws Exception {
        asRole("SUPER_ADMIN");
        AppUser user = new AppUser();
        user.setId(17L);
        user.setFullName("Seeded account");
        user.setRole("MEMBER");
        user.setPhone("private-contact");
        user.setIsActive(true);
        when(users.findAll(any(Pageable.class))).thenAnswer(invocation ->
                new PageImpl<>(List.of(user), invocation.getArgument(0), 1));
        var response = secured(userController).getPlatformUserSummary(-1, 500).getBody();
        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(100);
        assertThat(response.content().get(0).id()).isEqualTo(17L);
        assertThat(new ObjectMapper().writeValueAsString(response)).doesNotContain("phone", "private-contact", "govtId", "flatNo");
    }

    @Test
    void platformCommunityInventoryIncludesInactiveRecordsWithoutInviteCodes() {
        Community inactive = new Community();
        inactive.setId(7L);
        inactive.setName("Test community");
        inactive.setType("OTHER");
        inactive.setActive(false);
        inactive.setInviteCode("private-invite");
        when(communityRepository.findAll()).thenReturn(List.of(inactive));
        when(modules.getEnabledModuleKeys(7L)).thenReturn(List.of("MARKETPLACE"));
        var response = communityService.getPlatformCommunities();
        assertThat(response).hasSize(1);
        assertThat(response.get(0).getActive()).isFalse();
        assertThat(response.get(0).getInviteCode()).isNull();
    }
}
