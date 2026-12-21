package com.manacommunity.api.unit.service;

import com.manacommunity.api.controller.CommunityModuleController;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CommunityModuleScopeTest {

    private final CommunityModuleService service = mock(CommunityModuleService.class);
    private final CommunityModuleController controller = new CommunityModuleController(service);

    private UserPrincipal principal(String role, Long communityId) {
        return new UserPrincipal(42L, "test@example.test", "", List.of(new SimpleGrantedAuthority(role)), null, communityId);
    }

    @Test
    void otherCommunityReadsAreRejectedBeforeServiceInvocation() {
        UserPrincipal communityAdmin = principal("ROLE_COMMUNITY_ADMIN", 10L);
        assertThatThrownBy(() -> controller.getModules(20L, communityAdmin))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.getEnabledKeys(20L, communityAdmin))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.getEnabledKeys(20L, null))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }

    @Test
    void ownCommunityAndPlatformAdminCanRead() {
        controller.getModules(10L, principal("ROLE_COMMUNITY_ADMIN", 10L));
        controller.getEnabledKeys(10L, principal("ROLE_USER", 10L));
        controller.getModules(20L, principal("ROLE_SUPER_ADMIN", null));
        verify(service).getModulesForCommunity(10L);
        verify(service).getEnabledModuleKeys(10L);
        verify(service).getModulesForCommunity(20L);
    }
}
