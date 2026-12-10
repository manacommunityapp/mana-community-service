package com.manacommunity.api.security;

import com.manacommunity.api.fulfillment.entity.OrderFulfillmentEvent;
import com.manacommunity.api.fulfillment.repository.OrderFulfillmentEventRepository;
import com.manacommunity.api.repository.ConversationParticipantRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyGameRoomRepository;
import com.manacommunity.api.sports.repository.SportsTournamentConfigRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Who may listen on the visitor, order status and platform channels. */
class LiveChannelAccessTest {

    private static final long SOCIETY = 7L;
    private static final long OTHER_SOCIETY = 8L;

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final CommunityMembershipService membership = mock(CommunityMembershipService.class);
    private final OrderFulfillmentEventRepository orderEvents = mock(OrderFulfillmentEventRepository.class);
    private StompSubscriptionInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new StompSubscriptionInterceptor(users, mock(ConversationParticipantRepository.class),
                mock(SportsTournamentConfigRepository.class), mock(SportsTournamentMatchRepository.class),
                mock(KittyPartyGameRoomRepository.class), membership);
        ReflectionTestUtils.setField(interceptor, "fulfillmentEventRepository", orderEvents);
        user(1L, "RESIDENT");
        user(2L, "GUARD");
        user(3L, "ADMIN");
        user(4L, "SUPER_ADMIN");
        // Everyone here belongs to SOCIETY only.
        when(membership.isUserAuthorizedForCommunity(anyLong(), anyLong()))
                .thenAnswer(call -> call.<Long>getArgument(1) == SOCIETY);
        order("ORD-1", SOCIETY);
        order("ORD-2", OTHER_SOCIETY);
    }

    @Test
    void visitorUpdatesAreForTheGateAndTheOffice() {
        assertThat(mayListen(2L, "/topic/community/7/visitors")).isTrue();
        assertThat(mayListen(3L, "/topic/community/7/visitors")).isTrue();
        assertThat(mayListen(1L, "/topic/community/7/visitors")).isFalse();
    }

    @Test
    void aGuardHearsOnlyTheirOwnSocietysVisitors() {
        assertThat(mayListen(2L, "/topic/community/8/visitors")).isFalse();
    }

    @Test
    void anOrderCanBeFollowedWithinItsSociety() {
        assertThat(mayListen(1L, "/topic/orders/ORD-1/status")).isTrue();
        assertThat(mayListen(1L, "/topic/orders/ORD-2/status")).isFalse();
        assertThat(mayListen(1L, "/topic/orders/NO-SUCH-ORDER/status")).isFalse();
    }

    @Test
    void aLaterRecordDoesNotMoveAnOrderToAnotherSociety() {
        List<OrderFulfillmentEvent> events = List.of(event(OTHER_SOCIETY), event(SOCIETY));
        when(orderEvents.findByOrderIdOrderByOccurredAtAsc("ORD-3")).thenReturn(events);

        assertThat(mayListen(1L, "/topic/orders/ORD-3/status")).isFalse();
    }

    @Test
    void platformFiguresAreForThePlatformAdministrator() {
        assertThat(mayListen(4L, "/topic/platform/ops")).isTrue();
        assertThat(mayListen(3L, "/topic/platform/ops")).isFalse();
    }

    private void user(long id, String role) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setRole(role);
        when(users.findById(id)).thenReturn(Optional.of(user));
    }

    private void order(String orderId, long communityId) {
        List<OrderFulfillmentEvent> events = List.of(event(communityId));
        when(orderEvents.findByOrderIdOrderByOccurredAtAsc(orderId)).thenReturn(events);
    }

    private static OrderFulfillmentEvent event(long communityId) {
        return OrderFulfillmentEvent.builder().communityId(communityId).build();
    }

    private boolean mayListen(long userId, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setUser(new UsernamePasswordAuthenticationToken(String.valueOf(userId), null, List.of()));
        accessor.setLeaveMutable(true);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        return interceptor.preSend(message, mock(MessageChannel.class)) != null;
    }
}
