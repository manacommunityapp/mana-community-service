package com.manacommunity.api.unit.controller;

import com.manacommunity.api.controller.CommunityDirectoryController;
import com.manacommunity.api.dto.CommunityLeaderResponse;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.CommunityLeader;
import com.manacommunity.api.repository.CommunityLeaderRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CommunityDirectoryController Unit Tests")
class CommunityDirectoryControllerTest {

    @Mock
    private CommunityLeaderRepository leaderRepo;

    @Mock
    private CommunityRepository communityRepo;

    @Mock
    private AppUserRepository userRepo;

    @Mock
    private LoggedInUserService loggedInUserService;

    @InjectMocks
    private CommunityDirectoryController controller;

    @Test
    @DisplayName("getActive maps leader user fields and is annotated @Transactional(readOnly = true)")
    void getActiveMapsLeaderUserFields() throws Exception {
        Community comm = Community.builder().id(10L).name("Palm Meadows").build();
        AppUser caller = AppUser.builder().id(4L).fullName("Caller").community(comm).build();
        AppUser leaderUser = AppUser.builder()
                .id(4L)
                .fullName("Sandeep")
                .flatNo("A-101")
                .block("A")
                .community(comm)
                .build();
        CommunityLeader leader = CommunityLeader.builder()
                .id(1L)
                .community(comm)
                .user(leaderUser)
                .designation("President")
                .committee("MC")
                .displayOrder(1)
                .isActive(true)
                .build();

        UserPrincipal principal = new UserPrincipal(4L, "caller@example.com", "pw", List.of(), caller, 10L);
        when(loggedInUserService.resolve(principal)).thenReturn(caller);
        when(leaderRepo.findByCommunityIdAndIsActiveTrueOrderByDisplayOrderAsc(10L))
                .thenReturn(List.of(leader));

        List<CommunityLeaderResponse> result = controller.getActive(principal).getBody();
        assertThat(result).hasSize(1);
        assertThat(result.get(0).fullName()).isEqualTo("Sandeep");
        assertThat(result.get(0).flatNo()).isEqualTo("A-101");

        Method m = CommunityDirectoryController.class.getMethod("getActive", UserPrincipal.class);
        Transactional tx = m.getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.readOnly()).isTrue();
    }
}
