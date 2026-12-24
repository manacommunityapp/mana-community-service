package com.manacommunity.api.unit.service;

import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.controller.SportsStreamController;
import com.manacommunity.api.sports.dto.SportsStreamChatRequest;
import com.manacommunity.api.sports.dto.StreamTarget;
import com.manacommunity.api.sports.service.SportsStreamService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_SPORTS_MAIN;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Official commentary is for organisers; anyone who may watch can chat. */
class SportsStreamControllerTest {

    private final SportsStreamService streams = mock(SportsStreamService.class);
    private final LoggedInUserService users = mock(LoggedInUserService.class);
    private final PermissionCheckService permissions = mock(PermissionCheckService.class);
    private final SportsStreamController controller = new SportsStreamController(streams, users, permissions);
    private final UserPrincipal viewer = new UserPrincipal(1L, "viewer@mana.test", "", List.of());
    private final AppUser user = AppUser.builder().id(1L).build();

    @Test
    void aViewerCannotPostCommentary() {
        doThrow(new AccessDeniedException("no")).when(permissions).requireAnyPermission(viewer, CREATE_EDIT_SPORTS_MAIN);

        assertThatThrownBy(() -> controller.postMessage(9L, message(true), viewer)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(streams);
    }

    @Test
    void aViewerCanChat() {
        when(users.resolve(viewer)).thenReturn(user);
        doThrow(new AccessDeniedException("no")).when(permissions).requireAnyPermission(viewer, CREATE_EDIT_SPORTS_MAIN);

        controller.postMessage(9L, message(false), viewer);

        verify(streams).postMessage(StreamTarget.match(9L), "hello", user);
    }

    private static SportsStreamChatRequest message(boolean commentary) {
        SportsStreamChatRequest request = new SportsStreamChatRequest();
        request.setText("hello");
        request.setCommentary(commentary);
        return request;
    }
}
