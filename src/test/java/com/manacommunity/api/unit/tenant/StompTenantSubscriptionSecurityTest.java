package com.manacommunity.api.unit.tenant;

import com.manacommunity.api.events.entity.EventAuctionItem;
import com.manacommunity.api.events.repository.EventAuctionItemRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.ConversationParticipantRepository;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.security.StompSubscriptionInterceptor;
import com.manacommunity.api.socialcircle.repository.KittyPartyGameRoomRepository;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.sports.repository.SportsTournamentConfigRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.platform.websocket.StompSecurityChannelInterceptor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("STOMP Tenant Topic Subscription Security Test")
class StompTenantSubscriptionSecurityTest {

    @Mock
    private AppUserRepository userRepository;

    @Mock
    private ConversationParticipantRepository participantRepository;

    @Mock
    private SportsTournamentConfigRepository configRepository;

    @Mock
    private SportsTournamentMatchRepository matchRepository;

    @Mock
    private KittyPartyGameRoomRepository gameRoomRepository;

    @Mock
    private CommunityMembershipService membershipService;

    @Mock
    private MessageChannel channel;

    private StompSubscriptionInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new StompSubscriptionInterceptor(
                userRepository,
                participantRepository,
                configRepository,
                matchRepository,
                gameRoomRepository,
                membershipService
        );
    }

    private Message<?> createSubscribeMessage(Long userId, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        if (userId != null) {
            accessor.setUser(new UsernamePasswordAuthenticationToken(String.valueOf(userId), null));
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    @DisplayName("Resident subscribing to own community topic is permitted")
    void residentSubscribingToOwnCommunityTopicSucceeds() {
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(100L))).thenReturn(true);

        Message<?> msg = createSubscribeMessage(10L, "/topic/community/100/events");
        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("Resident subscribing to cross-tenant community topic is dropped (rejected)")
    void residentSubscribingToCrossTenantCommunityTopicIsDropped() {
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(200L))).thenReturn(false);

        Message<?> msg = createSubscribeMessage(10L, "/topic/community/200/events");
        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isNull();
    }

    @Test
    @DisplayName("Cross-tenant emergency broadcast subscription is dropped")
    void crossTenantEmergencyTopicSubscriptionIsDropped() {
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(999L))).thenReturn(false);

        Message<?> msg = createSubscribeMessage(10L, "/topic/emergency/999");
        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isNull();
    }

    @Test
    @DisplayName("Auction subscription for own community is permitted")
    void auctionSubscriptionForOwnCommunitySucceeds() {
        Community comm = Community.builder().name("Palm Grove").build();
        comm.setId(100L);
        SportsTournamentConfig config = SportsTournamentConfig.builder().community(comm).build();
        config.setId(45L);

        when(configRepository.findById(45L)).thenReturn(Optional.of(config));
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(100L))).thenReturn(true);

        Message<?> msg = createSubscribeMessage(10L, "/topic/auction/45");
        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("Auction subscription for other community is dropped")
    void auctionSubscriptionForOtherCommunityIsDropped() {
        Community comm = Community.builder().name("Other Estate").build();
        comm.setId(200L);
        SportsTournamentConfig config = SportsTournamentConfig.builder().community(comm).build();
        config.setId(45L);

        when(configRepository.findById(45L)).thenReturn(Optional.of(config));
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(200L))).thenReturn(false);

        Message<?> msg = createSubscribeMessage(10L, "/topic/auction/45");
        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isNull();
    }

    @Test
    @DisplayName("Unauthenticated subscribe is rejected")
    void unauthenticatedSubscribeIsRejected() {
        Message<?> msg = createSubscribeMessage(null, "/topic/community/100/events");
        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isNull();
    }

    @Test
    @DisplayName("Unmapped topic destination under /topic/ is rejected by default")
    void unmappedTopicDestinationIsRejectedByDefault() {
        Message<?> msg = createSubscribeMessage(10L, "/topic/secret-internal-backdoor");
        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isNull();
    }

    @Test
    @DisplayName("Plural /topic/matches/{id}/live is permitted for own community and dropped cross-tenant")
    void pluralMatchesLiveTopicChecksCommunity() {
        Community comm = Community.builder().name("Palm Grove").build();
        comm.setId(100L);
        SportsTournamentMatch match = new SportsTournamentMatch();
        match.setId(55L);
        match.setCommunity(comm);

        when(matchRepository.findById(55L)).thenReturn(Optional.of(match));
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(100L))).thenReturn(true);
        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/matches/55/live"), channel)).isNotNull();

        when(membershipService.isUserAuthorizedForCommunity(eq(20L), eq(100L))).thenReturn(false);
        assertThat(interceptor.preSend(createSubscribeMessage(20L, "/topic/matches/55/live"), channel)).isNull();
    }

    @Test
    @DisplayName("/topic/sports/live is permitted for authenticated community member")
    void sportsLiveTopicPermitsAuthenticatedMember() {
        AppUser user = new AppUser();
        user.setId(10L);
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(membershipService.getAuthorizedCommunityIds(user)).thenReturn(Set.of(100L));

        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/sports/live"), channel)).isNotNull();
    }

    @Test
    @DisplayName("EventAuctionItem /topic/auction/{itemId} resolves community via EventAuctionItemRepository")
    void eventAuctionItemTopicChecksCommunity() {
        EventAuctionItemRepository eventItemRepo = org.mockito.Mockito.mock(EventAuctionItemRepository.class);
        SportsAuctionConfigRepository sportsAuctionRepo = org.mockito.Mockito.mock(SportsAuctionConfigRepository.class);
        ReflectionTestUtils.setField(interceptor, "eventAuctionItemRepository", eventItemRepo);
        ReflectionTestUtils.setField(interceptor, "sportsAuctionConfigRepository", sportsAuctionRepo);

        Community comm = Community.builder().name("Palm Grove").build();
        comm.setId(100L);
        EventAuctionItem item = EventAuctionItem.builder().community(comm).name("Silver Lamp").build();
        item.setId(77L);

        when(configRepository.findById(77L)).thenReturn(Optional.empty());
        when(sportsAuctionRepo.findById(77L)).thenReturn(Optional.empty());
        when(eventItemRepo.findById(77L)).thenReturn(Optional.of(item));
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(100L))).thenReturn(true);

        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/auction/77"), channel)).isNotNull();
    }

    @Test
    @DisplayName("Dedicated /topic/sports-auction/{configId} enforces SportsAuctionConfig community even if legacy ID collides")
    void dedicatedSportsAuctionTopicIgnoresOtherConfigIdCollision() {
        SportsAuctionConfigRepository sportsAuctionRepo = org.mockito.Mockito.mock(SportsAuctionConfigRepository.class);
        ReflectionTestUtils.setField(interceptor, "sportsAuctionConfigRepository", sportsAuctionRepo);

        Community commA = Community.builder().name("Comm A").build();
        commA.setId(100L);

        com.manacommunity.api.sports.model.SportsAuctionConfig sportsAuction =
                com.manacommunity.api.sports.model.SportsAuctionConfig.builder().id(45L).community(commA).build();

        when(sportsAuctionRepo.findById(45L)).thenReturn(Optional.of(sportsAuction));
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(100L))).thenReturn(true);
        when(membershipService.isUserAuthorizedForCommunity(eq(20L), eq(100L))).thenReturn(false);

        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/sports-auction/45"), channel)).isNotNull();
        assertThat(interceptor.preSend(createSubscribeMessage(20L, "/topic/sports-auction/45"), channel)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/queue/**", "/queue/notifications-userabc", "/topic*/**", "/topic/**",
            "/topic/community/100/*", "/user/queue/**", "/user/42/queue/notifications", "/**"})
    @DisplayName("Only exact topic and own-queue addresses can be subscribed to")
    void otherAddressFormsAreRefused(String destination) {
        assertThat(interceptor.preSend(createSubscribeMessage(10L, destination), channel)).isNull();
    }

    @Test
    @DisplayName("A signed-in user still receives their own private messages")
    void ownPrivateQueueIsAllowed() {
        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/user/queue/notifications"), channel)).isNotNull();
    }

    @Test
    @DisplayName("Attendance alerts reach office staff of the society, not every resident")
    void officeTopicNeedsAnOfficeRole() {
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(100L))).thenReturn(true);
        AppUser user = new AppUser();
        user.setRole("RESIDENT");
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));

        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/community/100/timeguard"), channel)).isNull();

        user.setRole("ESTATE_MANAGER");
        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/community/100/timeguard"), channel)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/community/100", "/queue/notifications-userabc", "/user/42/queue/notifications"})
    @DisplayName("Clients send only to application handlers")
    void clientsCanOnlySendToApplicationHandlers(String destination) {
        StompSecurityChannelInterceptor sendGuard = new StompSecurityChannelInterceptor(null, null);
        StompHeaderAccessor send = StompHeaderAccessor.create(StompCommand.SEND);
        send.setDestination(destination);

        assertThat(sendGuard.preSend(MessageBuilder.createMessage(new byte[0], send.getMessageHeaders()), channel)).isNull();

        StompHeaderAccessor allowed = StompHeaderAccessor.create(StompCommand.SEND);
        allowed.setDestination("/app/chat/typing");
        assertThat(sendGuard.preSend(MessageBuilder.createMessage(new byte[0], allowed.getMessageHeaders()), channel)).isNotNull();
    }

    @Test
    @DisplayName("Presence topic allows own user or same-community member, rejects cross-tenant user")
    void presenceTopicEnforcesCommunityIsolation() {
        Community commA = Community.builder().name("Palm Grove").build();
        commA.setId(100L);
        AppUser peer = new AppUser();
        peer.setId(20L);
        peer.setCommunity(commA);
        when(userRepository.findById(20L)).thenReturn(Optional.of(peer));
        when(membershipService.isUserAuthorizedForCommunity(eq(10L), eq(100L))).thenReturn(true);
        when(membershipService.isUserAuthorizedForCommunity(eq(99L), eq(100L))).thenReturn(false);

        assertThat(interceptor.preSend(createSubscribeMessage(20L, "/topic/presence/20"), channel)).isNotNull();
        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/presence/20"), channel)).isNotNull();
        assertThat(interceptor.preSend(createSubscribeMessage(99L, "/topic/presence/20"), channel)).isNull();
    }

    @Test
    @DisplayName("Typing topic under /topic/conversation/{id}/typing requires conversation membership")
    void conversationTypingTopicRequiresMembership() {
        when(participantRepository.findByConversationIdAndUserId(50L, 10L))
                .thenReturn(Optional.of(new com.manacommunity.api.model.ConversationParticipant()));
        when(participantRepository.findByConversationIdAndUserId(50L, 99L))
                .thenReturn(Optional.empty());

        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/conversation/50/typing"), channel)).isNotNull();
        assertThat(interceptor.preSend(createSubscribeMessage(99L, "/topic/conversation/50/typing"), channel)).isNull();
    }

    @Test
    @DisplayName("User notification topic allows only matching user and conversation edits require membership")
    void userNotificationTopicAndConversationEditsEnforceOwnership() {
        when(participantRepository.findByConversationIdAndUserId(50L, 10L))
                .thenReturn(Optional.of(new com.manacommunity.api.model.ConversationParticipant()));
        when(participantRepository.findByConversationIdAndUserId(50L, 99L))
                .thenReturn(Optional.empty());

        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/user/10/notifications"), channel)).isNotNull();
        assertThat(interceptor.preSend(createSubscribeMessage(99L, "/topic/user/10/notifications"), channel)).isNull();
        assertThat(interceptor.preSend(createSubscribeMessage(10L, "/topic/conversation/50/edits"), channel)).isNotNull();
        assertThat(interceptor.preSend(createSubscribeMessage(99L, "/topic/conversation/50/edits"), channel)).isNull();
    }
}
