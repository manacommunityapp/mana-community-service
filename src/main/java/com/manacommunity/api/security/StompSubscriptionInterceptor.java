package com.manacommunity.api.security;

import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.events.repository.EventAuctionItemRepository;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.fulfillment.service.OrderTrackingAccess;
import com.manacommunity.api.repository.ConversationParticipantRepository;
import com.manacommunity.api.social.repository.SocialGroupMemberRepository;
import com.manacommunity.api.social.repository.SocialGroupRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyGameRoomRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyMemberRepository;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsTournamentConfigRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Authorizes STOMP SUBSCRIBE frames against the subscribing user's verified memberships.
 *
 * <p>Every topic that carries a tenant or resource ID (community, conversation, match,
 * auction, user, emergency, noticeboard, kitty game) is checked against the authenticated
 * principal via {@link CommunityMembershipService}. An unauthorized subscribe is silently
 * dropped (returns {@code null}), which the STOMP spec treats as a rejected subscription.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StompSubscriptionInterceptor implements ChannelInterceptor {

    private static final Pattern CONVERSATION_TOPIC = Pattern.compile("^/topic/conversation/(\\d+)(?:/(?:typing|edits))?$");
    private static final Pattern COMM_CONVERSATION_TOPIC = Pattern.compile("^/topic/comm/conversation/([0-9a-fA-F-]{36})$");
    private static final Pattern COMM_USER_TOPIC         = Pattern.compile("^/topic/comm/user/(\\d+)$");
    private static final Pattern GROUP_MESSAGES_TOPIC    = Pattern.compile("^/topic/groups/([^/]+)/messages$");
    private static final Pattern CHAT_USER_TOPIC    = Pattern.compile("^/topic/chat-user/(\\d+)$");
    private static final Pattern PRESENCE_TOPIC     = Pattern.compile("^/topic/presence/(\\d+)$");
    private static final Pattern NOTIFICATION_TOPIC = Pattern.compile("^/topic/notifications/(\\d+)$");
    private static final Pattern USER_NOTIFICATION_TOPIC = Pattern.compile("^/topic/user/(\\d+)/notifications$");
    private static final Pattern AUCTION_TOPIC      = Pattern.compile("^/topic/auction/(\\d+)$");
    private static final Pattern SPORTS_AUCTION_TOPIC = Pattern.compile("^/topic/sports-auction/(\\d+)$");
    private static final Pattern MATCH_TOPIC        = Pattern.compile("^/topic/match(?:es)?/(\\d+)(?:/.*)?$");
    private static final Pattern EVENT_STREAM_TOPIC = Pattern.compile("^/topic/events/(\\d+)/stream$");
    private static final Pattern SPORTS_LIVE_TOPIC  = Pattern.compile("^/topic/sports/live(?:/.*)?$");
    private static final Pattern KITTY_GAME_TOPIC   = Pattern.compile("^/topic/kitty-games/(\\d+)$");
    private static final Pattern COMMUNITY_TOPIC    = Pattern.compile("^/topic/community/(\\d+)(?:/.*)?$");
    private static final Pattern BROADCAST_TOPIC    = Pattern.compile("^/topic/broadcast/(\\d+)(?:/.*)?$");
    private static final Pattern EMERGENCY_TOPIC    = Pattern.compile("^/topic/emergency/(\\d+)(?:/.*)?$");
    private static final Pattern NOTICEBOARD_TOPIC  = Pattern.compile("^/topic/noticeboard/(\\d+)(?:/.*)?$");

    /** Society channels that name people or show office figures: members are not enough. */
    private static final Pattern OFFICE_TOPIC =
            Pattern.compile("^/topic/community/(\\d+)/(?:timeguard|manager-dashboard)(?:/.*)?$");
    private static final String[] OFFICE_ROLES = {"ADMIN", "SOCIETY_ADMIN", "COMMUNITY_ADMIN", "SUPER_ADMIN",
            "ESTATE_MANAGER", "FACILITY_MANAGER", "HR_ADMIN"};

    /** Visitor decisions carry the visitor's details: for the gate and the office, not every resident. */
    private static final Pattern GATE_TOPIC = Pattern.compile("^/topic/community/(\\d+)/visitors$");
    private static final String[] GATE_ROLES = {"GUARD", "SECURITY", "SECURITY_GUARD", "SECURITY_STAFF",
            "SECURITY_HEAD", "STAFF", "FACILITY_ADMIN", "VISITORS_ADMIN"};

    private static final Pattern ORDER_STATUS_TOPIC = Pattern.compile("^/topic/orders/([A-Za-z0-9_-]+)/status$");
    private static final String PLATFORM_OPS_TOPIC = "/topic/platform/ops";

    private final AppUserRepository userRepository;
    private final ConversationParticipantRepository participantRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private com.manacommunity.api.comm.service.CommRedisStateService commRedisStateService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private com.manacommunity.api.comm.repository.CommConversationRepository commConversationRepository;
    private final SportsTournamentConfigRepository configRepository;
    private final SportsTournamentMatchRepository matchRepository;
    private final KittyPartyGameRoomRepository gameRoomRepository;
    private final CommunityMembershipService membershipService;

    @Autowired(required = false)
    private SportsAuctionConfigRepository sportsAuctionConfigRepository;

    @Autowired(required = false)
    private EventAuctionItemRepository eventAuctionItemRepository;

    @Autowired(required = false)
    private EventCommunityRepository eventCommunityRepository;

    @Autowired(required = false)
    private OrderTrackingAccess orderTrackingAccess;

    @Autowired(required = false)
    private SocialGroupRepository socialGroupRepository;

    @Autowired(required = false)
    private SocialGroupMemberRepository socialGroupMemberRepository;

    @Autowired(required = false)
    private KittyPartyMemberRepository kittyPartyMemberRepository;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || !StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            return message;
        }

        String destination = accessor.getDestination();
        if (destination == null) return message;

        Long userId = extractUserId(accessor);
        if (userId == null) {
            log.warn("STOMP SUBSCRIBE rejected: no authenticated user for {}", destination);
            return null;
        }

        if (!isAuthorized(userId, destination)) {
            log.warn("STOMP SUBSCRIBE rejected: user={} destination={}", userId, destination);
            return null;
        }

        return message;
    }

    private boolean isAuthorized(Long userId, String destination) {
        // A subscription names one address exactly; patterns are not accepted.
        if (destination.indexOf('*') >= 0 || destination.indexOf('?') >= 0 || destination.indexOf('{') >= 0) {
            return false;
        }
        // Private messages: the server maps this address to the subscriber's own session.
        if (destination.startsWith("/user/queue/")) {
            return true;
        }
        if (!destination.startsWith("/topic/")) {
            return false;
        }

        Matcher m;

        m = CHAT_USER_TOPIC.matcher(destination);
        if (m.matches()) {
            long targetUserId = Long.parseLong(m.group(1));
            return userId.equals(targetUserId);
        }

        m = PRESENCE_TOPIC.matcher(destination);
        if (m.matches()) {
            long targetUserId = Long.parseLong(m.group(1));
            if (userId.equals(targetUserId)) {
                return true;
            }
            return userRepository.findById(targetUserId)
                    .map(AppUser::getCommunity)
                    .map(c -> c != null && membershipService.isUserAuthorizedForCommunity(userId, c.getId()))
                    .orElse(false);
        }

        m = NOTIFICATION_TOPIC.matcher(destination);
        if (m.matches()) {
            long targetUserId = Long.parseLong(m.group(1));
            return userId.equals(targetUserId);
        }

        m = USER_NOTIFICATION_TOPIC.matcher(destination);
        if (m.matches()) {
            long targetUserId = Long.parseLong(m.group(1));
            return userId.equals(targetUserId);
        }

        m = CONVERSATION_TOPIC.matcher(destination);
        if (m.matches()) {
            long conversationId = Long.parseLong(m.group(1));
            return participantRepository.findByConversationIdAndUserId(conversationId, userId)
                    .isPresent();
        }

        m = COMM_CONVERSATION_TOPIC.matcher(destination);
        if (m.matches()) {
            java.util.UUID commConvId = java.util.UUID.fromString(m.group(1));
            return commRedisStateService != null && commRedisStateService.isActiveMember(commConvId, userId);
        }

        m = COMM_USER_TOPIC.matcher(destination);
        if (m.matches()) {
            long targetUserId = Long.parseLong(m.group(1));
            return targetUserId == userId;
        }

        m = GROUP_MESSAGES_TOPIC.matcher(destination);
        if (m.matches()) {
            String rawGroupId = m.group(1);
            try {
                java.util.UUID uuid = java.util.UUID.fromString(rawGroupId);
                return commRedisStateService != null && commRedisStateService.isActiveMember(uuid, userId);
            } catch (IllegalArgumentException ignored) {
                try {
                    long legacyId = Long.parseLong(rawGroupId);
                    if (socialGroupRepository != null && socialGroupRepository.existsById(legacyId)) {
                        return socialGroupMemberRepository != null
                                && socialGroupMemberRepository.existsByGroupIdAndUserId(legacyId, userId);
                    }
                    if (commConversationRepository != null && commRedisStateService != null) {
                        var commOpt = commConversationRepository.findByLegacyId(legacyId);
                        if (commOpt.isPresent()) {
                            return commRedisStateService.isActiveMember(commOpt.get().getId(), userId);
                        }
                    }
                    return participantRepository.findByConversationIdAndUserId(legacyId, userId).isPresent();
                } catch (NumberFormatException nfe) {
                    return false;
                }
            }
        }

        m = GATE_TOPIC.matcher(destination);
        if (m.matches()) {
            long communityId = Long.parseLong(m.group(1));
            return membershipService.isUserAuthorizedForCommunity(userId, communityId)
                    && (isOffice(userId) || hasAnyRole(userId, GATE_ROLES));
        }

        // An order's status can be followed by whoever may see its tracking.
        m = ORDER_STATUS_TOPIC.matcher(destination);
        if (m.matches()) {
            String orderId = m.group(1);
            return orderTrackingAccess != null && userRepository.findById(userId)
                    .map(user -> orderTrackingAccess.of(user, orderId).canView())
                    .orElse(false);
        }

        // Platform-wide figures: the same people as the platform operations pages.
        if (PLATFORM_OPS_TOPIC.equals(destination)) {
            return hasAnyRole(userId, PermissionConstants.ROLE_SUPER_ADMIN);
        }

        m = OFFICE_TOPIC.matcher(destination);
        if (m.matches()) {
            long communityId = Long.parseLong(m.group(1));
            return membershipService.isUserAuthorizedForCommunity(userId, communityId) && isOffice(userId);
        }

        m = COMMUNITY_TOPIC.matcher(destination);
        if (m.matches()) {
            long communityId = Long.parseLong(m.group(1));
            return membershipService.isUserAuthorizedForCommunity(userId, communityId);
        }

        m = BROADCAST_TOPIC.matcher(destination);
        if (m.matches()) {
            long communityId = Long.parseLong(m.group(1));
            return membershipService.isUserAuthorizedForCommunity(userId, communityId);
        }

        m = EMERGENCY_TOPIC.matcher(destination);
        if (m.matches()) {
            long communityId = Long.parseLong(m.group(1));
            return membershipService.isUserAuthorizedForCommunity(userId, communityId);
        }

        m = NOTICEBOARD_TOPIC.matcher(destination);
        if (m.matches()) {
            long communityId = Long.parseLong(m.group(1));
            return membershipService.isUserAuthorizedForCommunity(userId, communityId);
        }

        m = SPORTS_AUCTION_TOPIC.matcher(destination);
        if (m.matches()) {
            long configId = Long.parseLong(m.group(1));
            Long communityId = resolveSportsAuctionCommunityId(configId);
            return communityId != null && membershipService.isUserAuthorizedForCommunity(userId, communityId);
        }

        m = AUCTION_TOPIC.matcher(destination);
        if (m.matches()) {
            long configId = Long.parseLong(m.group(1));
            return isAuthorizedForLegacyAuctionTopic(userId, configId);
        }

        m = MATCH_TOPIC.matcher(destination);
        if (m.matches()) {
            long matchId = Long.parseLong(m.group(1));
            return isUserInResourceCommunity(userId, matchId, ResourceType.MATCH);
        }

        m = EVENT_STREAM_TOPIC.matcher(destination);
        if (m.matches()) {
            long eventId = Long.parseLong(m.group(1));
            return eventCommunityRepository != null && eventCommunityRepository.findById(eventId)
                    .map(e -> membershipService.isUserAuthorizedForCommunity(userId, e.getCommunity().getId()))
                    .orElse(false);
        }

        if (SPORTS_LIVE_TOPIC.matcher(destination).matches()) {
            return userRepository.findById(userId)
                    .map(u -> u.hasRole(PermissionConstants.ROLE_SUPER_ADMIN)
                            || !membershipService.getAuthorizedCommunityIds(u).isEmpty())
                    .orElse(false);
        }

        m = KITTY_GAME_TOPIC.matcher(destination);
        if (m.matches()) {
            long gameRoomId = Long.parseLong(m.group(1));
            return isAuthorizedForKittyGame(userId, gameRoomId);
        }

        // Default-deny for unrecognized topics
        log.warn("STOMP SUBSCRIBE rejected: unmapped topic {}", destination);
        return false;
    }

    private boolean isOffice(Long userId) {
        return hasAnyRole(userId, OFFICE_ROLES);
    }

    private boolean hasAnyRole(Long userId, String... roles) {
        return userRepository.findById(userId)
                .map(u -> java.util.Arrays.stream(roles).anyMatch(u::hasRole))
                .orElse(false);
    }

    private boolean isAuthorizedForKittyGame(Long userId, long roomId) {
        return gameRoomRepository.findById(roomId)
                .filter(room -> room.getCircle() != null)
                .map(room -> {
                    Long circleId = room.getCircle().getId();
                    Long communityId = room.getCircle().getCommunity() != null
                            ? room.getCircle().getCommunity().getId() : null;
                    return communityId != null
                            && membershipService.isUserAuthorizedForCommunity(userId, communityId)
                            && kittyPartyMemberRepository != null
                            && kittyPartyMemberRepository.existsByCircleIdAndUserIdAndMembershipStatus(
                                    circleId, userId, "ACTIVE");
                })
                .orElse(false);
    }

    private boolean isUserInResourceCommunity(Long userId, long resourceId, ResourceType type) {
        Long resourceCommunityId = switch (type) {
            case AUCTION_CONFIG -> resolveAuctionCommunityId(resourceId);
            case MATCH -> matchRepository.findById(resourceId)
                    .map(m -> m.getCommunity() != null ? m.getCommunity().getId() : null)
                    .orElse(null);
            case KITTY_GAME -> gameRoomRepository.findById(resourceId)
                    .map(gr -> gr.getCircle() != null && gr.getCircle().getCommunity() != null
                            ? gr.getCircle().getCommunity().getId()
                            : null)
                    .orElse(null);
        };
        if (resourceCommunityId == null) return false;

        return membershipService.isUserAuthorizedForCommunity(userId, resourceCommunityId);
    }

    private Long resolveSportsAuctionCommunityId(long configId) {
        if (sportsAuctionConfigRepository == null) return null;
        return sportsAuctionConfigRepository.findById(configId)
                .map(c -> {
                    if (c.getCommunity() != null) return c.getCommunity().getId();
                    if (c.getEvent() != null && c.getEvent().getCommunity() != null) return c.getEvent().getCommunity().getId();
                    if (c.getCreatedBy() != null && c.getCreatedBy().getCommunity() != null) return c.getCreatedBy().getCommunity().getId();
                    return null;
                })
                .orElse(null);
    }

    /**
     * Legacy shared topic {@code /topic/auction/{id}} can collide across
     * SportsTournamentConfig, SportsAuctionConfig, and EventAuctionItem tables.
     * Check every matching entity rather than short-circuiting on the first table.
     */
    private boolean isAuthorizedForLegacyAuctionTopic(Long userId, long resourceId) {
        Long tournamentCommId = configRepository.findById(resourceId)
                .map(c -> c.getCommunity() != null ? c.getCommunity().getId() : null)
                .orElse(null);
        if (tournamentCommId != null && membershipService.isUserAuthorizedForCommunity(userId, tournamentCommId)) {
            return true;
        }
        Long sportsAuctionCommId = resolveSportsAuctionCommunityId(resourceId);
        if (sportsAuctionCommId != null && membershipService.isUserAuthorizedForCommunity(userId, sportsAuctionCommId)) {
            return true;
        }
        if (eventAuctionItemRepository != null) {
            Long eventItemCommId = eventAuctionItemRepository.findById(resourceId)
                    .map(item -> item.getCommunity() != null ? item.getCommunity().getId() : null)
                    .orElse(null);
            if (eventItemCommId != null && membershipService.isUserAuthorizedForCommunity(userId, eventItemCommId)) {
                return true;
            }
        }
        return false;
    }

    private Long resolveAuctionCommunityId(long resourceId) {
        Long cid = configRepository.findById(resourceId)
                .map(c -> c.getCommunity() != null ? c.getCommunity().getId() : null)
                .orElse(null);
        if (cid == null && sportsAuctionConfigRepository != null) {
            cid = sportsAuctionConfigRepository.findById(resourceId)
                    .map(c -> c.getCommunity() != null ? c.getCommunity().getId() : null)
                    .orElse(null);
        }
        if (cid == null && eventAuctionItemRepository != null) {
            cid = eventAuctionItemRepository.findById(resourceId)
                    .map(item -> item.getCommunity() != null ? item.getCommunity().getId() : null)
                    .orElse(null);
        }
        return cid;
    }

    private Long extractUserId(StompHeaderAccessor accessor) {
        Principal principal = accessor.getUser();
        if (principal == null) return null;
        if (principal instanceof UsernamePasswordAuthenticationToken auth) {
            Object p = auth.getPrincipal();
            if (p instanceof String s) {
                try {
                    return Long.parseLong(s);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }
        return null;
    }

    private enum ResourceType {
        AUCTION_CONFIG, MATCH, KITTY_GAME
    }
}
