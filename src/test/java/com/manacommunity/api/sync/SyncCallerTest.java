package com.manacommunity.api.sync;

import com.manacommunity.api.sync.SyncEnums.SyncEntityType;
import com.manacommunity.api.sync.SyncEnums.SyncOperation;
import com.manacommunity.api.sync.dto.SyncDtos.ClientMutationItem;
import com.manacommunity.api.sync.dto.SyncDtos.PullSyncRequest;
import com.manacommunity.api.sync.dto.SyncDtos.PushSyncBatchRequest;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.AuthorityUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

@DisplayName("Sync requests act as the signed-in user")
class SyncCallerTest {

    private static UserPrincipal user(long id, long communityId, String... authorities) {
        UserPrincipal principal = mock(UserPrincipal.class);
        lenient().when(principal.getUserId()).thenReturn(id);
        lenient().when(principal.getCommunityId()).thenReturn(communityId);
        lenient().doReturn(AuthorityUtils.createAuthorityList(authorities)).when(principal).getAuthorities();
        return principal;
    }

    private static PushSyncBatchRequest gatePush(long userId, long communityId) {
        return PushSyncBatchRequest.builder().userId(userId).communityId(communityId).deviceId("t")
                .mutations(List.of(ClientMutationItem.builder()
                        .clientMutationId("m1").entityType(SyncEntityType.VISITOR_PASS)
                        .operation(SyncOperation.UPDATE).passCode("VP-1").build()))
                .build();
    }

    @Test
    @DisplayName("A guard cannot record an entry as another guard")
    void replacesClaimedUser() {
        assertThat(SyncCaller.bind(gatePush(99, 1), user(55, 1, "Manage Gate")).getUserId()).isEqualTo(55L);
    }

    @Test
    @DisplayName("Entries for, and changes from, another community are refused")
    void refusesOtherCommunity() {
        UserPrincipal guard = user(55, 1, "Manage Gate");
        assertThatThrownBy(() -> SyncCaller.bind(gatePush(55, 2), guard)).isInstanceOf(AccessDeniedException.class);
        PullSyncRequest pull = PullSyncRequest.builder().userId(55L).communityId(2L).deviceId("t").build();
        assertThatThrownBy(() -> SyncCaller.bind(pull, guard)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("A resident cannot record gate entries but can sync other changes")
    void residentsCannotRecordEntries() {
        UserPrincipal resident = user(7, 1, "ROLE_MEMBER", "Create Visitor Pass");
        assertThatThrownBy(() -> SyncCaller.bind(gatePush(7, 1), resident)).isInstanceOf(AccessDeniedException.class);
        PushSyncBatchRequest empty = PushSyncBatchRequest.builder().userId(7L).communityId(1L).deviceId("p").build();
        assertThat(SyncCaller.bind(empty, resident).getUserId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("An unauthenticated request is refused")
    void refusesAnonymous() {
        assertThatThrownBy(() -> SyncCaller.bind(gatePush(55, 1), null)).isInstanceOf(AccessDeniedException.class);
    }
}
