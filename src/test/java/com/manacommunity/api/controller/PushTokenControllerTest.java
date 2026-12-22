package com.manacommunity.api.controller;

import com.manacommunity.api.model.PushToken;
import com.manacommunity.api.repository.PushTokenRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PushTokenControllerTest {

    @Mock private PushTokenRepository tokenRepo;
    @Mock private LoggedInUserService loggedInUserService;
    @InjectMocks private PushTokenController controller;

    @Test
    void deregisterTokenOnlyDeactivatesMatchingUserAndApp() {
        AppUser user = new AppUser();
        user.setId(42L);
        UserPrincipal principal = mock(UserPrincipal.class);
        when(loggedInUserService.resolve(principal)).thenReturn(user);

        PushToken communityToken = PushToken.builder()
                .user(user).token("ExponentPushToken[abc]").app("community").active(true).build();
        when(tokenRepo.findByToken("ExponentPushToken[abc]")).thenReturn(Optional.of(communityToken));

        controller.deregisterToken(principal, Map.of("token", "ExponentPushToken[abc]", "app", "gate"));
        assertThat(communityToken.isActive()).isTrue();
        verify(tokenRepo, never()).save(any());

        controller.deregisterToken(principal, Map.of("token", "ExponentPushToken[abc]", "app", "community"));
        assertThat(communityToken.isActive()).isFalse();
        verify(tokenRepo).save(communityToken);
    }
}
