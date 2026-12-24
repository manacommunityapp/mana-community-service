package com.manacommunity.api.communityops.move;

import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MoveRequestListTest {

    private final MoveRequestRepository moves = mock(MoveRequestRepository.class);
    private final MoveRequestService service = new MoveRequestService(moves,
            mock(MoveChecklistItemRepository.class), mock(MoveChecklistCompletionRepository.class));
    private final MoveRequest open = MoveRequest.builder().id(1L).residentUserId(50L).status(MoveStatus.REQUESTED).build();
    private final MoveRequest done = MoveRequest.builder().id(2L).residentUserId(50L).status(MoveStatus.COMPLETED).build();
    private final MoveRequest neighbours = MoveRequest.builder().id(3L).residentUserId(51L).status(MoveStatus.REQUESTED).build();

    @BeforeEach
    void setUp() {
        when(moves.findByResidentUserId(50L)).thenReturn(List.of(open, done));
        when(moves.findByCommunityId(1L)).thenReturn(List.of(open, done, neighbours));
        when(moves.findByCommunityIdAndStatus(1L, MoveStatus.REQUESTED)).thenReturn(List.of(open, neighbours));
    }

    @Test
    void residentSeesOnlyTheirOwn() {
        assertThat(service.list(caller(50L, "USER"), null)).containsExactly(open, done);
        assertThat(service.list(caller(50L, "USER"), MoveStatus.REQUESTED)).containsExactly(open);
    }

    @Test
    void staffSeeTheirSociety() {
        assertThat(service.list(caller(10L, "ADMIN"), null)).containsExactly(open, done, neighbours);
        assertThat(service.list(caller(11L, "GUARD"), MoveStatus.REQUESTED)).containsExactly(open, neighbours);
    }

    @Test
    void signInIsRequired() {
        assertThatThrownBy(() -> service.list(null, null)).isInstanceOf(AccessDeniedException.class);
    }

    private static UserPrincipal caller(long id, String role) {
        return new UserPrincipal(id, "u" + id + "@mana.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)), null, 1L);
    }
}
