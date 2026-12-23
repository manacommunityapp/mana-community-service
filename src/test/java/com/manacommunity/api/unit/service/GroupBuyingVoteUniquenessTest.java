package com.manacommunity.api.unit.service;

import com.manacommunity.api.groupbuying.dto.CreateDemandRequest;
import com.manacommunity.api.groupbuying.model.CommunityDemand;
import com.manacommunity.api.groupbuying.model.DemandStatus;
import com.manacommunity.api.groupbuying.repository.CommunityDemandRepository;
import com.manacommunity.api.groupbuying.service.GroupBuyingService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupBuyingVoteUniquenessTest {
    @Mock CommunityDemandRepository demands;
    @InjectMocks GroupBuyingService service;
    AppUser user;
    CommunityDemand demand;

    @BeforeEach void setup() {
        var community = new Community(); community.setId(1L);
        user = new AppUser(); user.setId(101L); user.setCommunity(community);
        demand = CommunityDemand.builder().id(31L).community(community).createdByUser(user)
                .title("Rice").category("Groceries").upvotesCount(3).interestedResidents(3)
                .legacyUpvotesCount(2).build();
    }

    @Test void firstVoteIncrementsBothCountersOnlyOnce() {
        when(demands.findByIdForUpdate(31L)).thenReturn(Optional.of(demand));
        when(demands.insertVote(31L, 101L)).thenReturn(1, 0);
        service.upvoteDemand(31L, user);
        service.upvoteDemand(31L, user);
        assertEquals(4, demand.getUpvotesCount());
        assertEquals(4, demand.getInterestedResidents());
        assertEquals(2, demand.getLegacyUpvotesCount());
        verify(demands, times(1)).save(demand);
    }

    @Test void repeatVoteIsSuccessfulWithoutWritingCounters() {
        when(demands.findByIdForUpdate(31L)).thenReturn(Optional.of(demand));
        when(demands.insertVote(31L, 101L)).thenReturn(0);
        assertDoesNotThrow(() -> service.upvoteDemand(31L, user));
        assertEquals(3, demand.getUpvotesCount());
        verify(demands, never()).save(any());
    }

    @Test void foreignCommunityCannotInsertVote() {
        when(demands.findByIdForUpdate(31L)).thenReturn(Optional.of(demand));
        var other = new Community(); other.setId(2L); user.setCommunity(other);
        assertThrows(AccessDeniedException.class, () -> service.upvoteDemand(31L, user));
        verify(demands, never()).insertVote(any(), any());
    }

    @Test void missingIdentityCannotVote() {
        when(demands.findByIdForUpdate(31L)).thenReturn(Optional.of(demand));
        user.setId(null);
        assertThrows(AccessDeniedException.class, () -> service.upvoteDemand(31L, user));
        verify(demands, never()).insertVote(any(), any());
    }

    @Test void closedDemandCannotInsertVote() {
        when(demands.findByIdForUpdate(31L)).thenReturn(Optional.of(demand));
        demand.setStatus(DemandStatus.FULFILLED);
        assertThrows(IllegalStateException.class, () -> service.upvoteDemand(31L, user));
        verify(demands, never()).insertVote(any(), any());
    }

    @Test void boardFlagsAreScopedToTheAuthenticatedViewer() {
        when(demands.findByCommunityIdOrderByUpvotesCountDesc(1L)).thenReturn(List.of(demand));
        when(demands.findVotedDemandIds(1L, 101L)).thenReturn(List.of(31L));
        when(demands.findVotedDemandIds(1L, 102L)).thenReturn(List.of());
        var voted = service.getDemandBoard(1L, 101L).get(0);
        assertTrue(voted.getHasUpvoted());
        assertEquals(2, voted.getLegacyUpvotes());
        assertFalse(service.getDemandBoard(1L, 102L).get(0).getHasUpvoted());
    }

    @Test void creationRecordsTheCreatorAsFirstVoter() {
        when(demands.saveAndFlush(any())).thenAnswer(call -> {
            CommunityDemand created = call.getArgument(0); created.setId(32L); return created;
        });
        var request = new CreateDemandRequest(); request.setTitle("Rice"); request.setCategory("Groceries");
        var result = service.createDemand(1L, user, request);
        assertTrue(result.getHasUpvoted()); assertEquals(1, result.getUpvotes());
        verify(demands).insertVote(32L, 101L);
    }
}
