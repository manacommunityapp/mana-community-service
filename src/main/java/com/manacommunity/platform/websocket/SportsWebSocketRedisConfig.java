package com.manacommunity.platform.websocket;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.time.Duration;

@Slf4j
@Configuration
public class SportsWebSocketRedisConfig {

    // ── Channel name constants ────────────────────────────────────────────────
    public static final String MATCH_EVENTS_CHANNEL    = "sports:match:events";
    public static final String AUCTION_EVENTS_CHANNEL  = "sports:auction:events";
    public static final String FEED_EVENTS_CHANNEL     = "sports:feed:events";
    public static final String EVENT_AUCTION_CHANNEL   = "community:event-auction:events";
    public static final String GROUP_ORDER_CHANNEL     = "community:grouporder:events";
    public static final String IOT_ALERTS_CHANNEL      = "community:iot:alerts";
    public static final String VISITOR_DECISIONS_CHANNEL = "community:visitor:decisions";
    public static final String CHAT_PRESENCE_CHANNEL   = "community:chat:presence";
    public static final String CHAT_EVENTS_CHANNEL     = "community:chat:events";
    public static final String STOMP_BROADCAST_CHANNEL = "community:stomp:broadcast";

    // ── Topic beans ───────────────────────────────────────────────────────────

    @Bean public ChannelTopic sportsMatchEventsTopic()   { return new ChannelTopic(MATCH_EVENTS_CHANNEL); }
    @Bean public ChannelTopic sportsAuctionEventsTopic() { return new ChannelTopic(AUCTION_EVENTS_CHANNEL); }
    @Bean public ChannelTopic sportsFeedEventsTopic()    { return new ChannelTopic(FEED_EVENTS_CHANNEL); }
    @Bean public ChannelTopic eventAuctionTopic()        { return new ChannelTopic(EVENT_AUCTION_CHANNEL); }
    @Bean public ChannelTopic groupOrderTopic()          { return new ChannelTopic(GROUP_ORDER_CHANNEL); }
    @Bean public ChannelTopic iotAlertsTopic()           { return new ChannelTopic(IOT_ALERTS_CHANNEL); }
    @Bean public ChannelTopic visitorDecisionsTopic()    { return new ChannelTopic(VISITOR_DECISIONS_CHANNEL); }
    @Bean public ChannelTopic chatPresenceTopic()        { return new ChannelTopic(CHAT_PRESENCE_CHANNEL); }
    @Bean public ChannelTopic chatEventsTopic()          { return new ChannelTopic(CHAT_EVENTS_CHANNEL); }
    @Bean public ChannelTopic stompBroadcastTopic()      { return new ChannelTopic(STOMP_BROADCAST_CHANNEL); }

    // ── Single listener container for all channels ───────────────────────────

    @Bean
    public RedisMessageListenerContainer sportsRedisMessageListenerContainer(
            @Autowired(required = false) RedisConnectionFactory connectionFactory,
            SportsMatchRedisSubscriber    matchSubscriber,
            SportsAuctionRedisSubscriber  auctionSubscriber,
            SportsFeedRedisSubscriber     feedSubscriber,
            EventAuctionRedisSubscriber   eventAuctionSubscriber,
            GroupOrderRedisSubscriber     groupOrderSubscriber,
            IoTAlertsRedisSubscriber      iotAlertsSubscriber,
            VisitorDecisionRedisSubscriber visitorDecisionSubscriber,
            ChatPresenceRedisSubscriber   chatPresenceSubscriber,
            ChatEventRedisSubscriber      chatEventSubscriber,
            ClusterStompRedisSubscriber   stompBroadcastSubscriber,
            ChannelTopic sportsMatchEventsTopic,
            ChannelTopic sportsAuctionEventsTopic,
            ChannelTopic sportsFeedEventsTopic,
            ChannelTopic eventAuctionTopic,
            ChannelTopic groupOrderTopic,
            ChannelTopic iotAlertsTopic,
            ChannelTopic visitorDecisionsTopic,
            ChannelTopic chatPresenceTopic,
            ChannelTopic chatEventsTopic,
            ChannelTopic stompBroadcastTopic) {

        if (connectionFactory == null) {
            log.warn("RedisConnectionFactory not available — all Redis Pub/Sub channels disabled (fallback to local in-memory messaging).");
            return null;
        }

        RedisMessageListenerContainer container =
                new PatientRedisListenerContainer(Duration.ofSeconds(60), Duration.ofSeconds(2));
        container.setConnectionFactory(connectionFactory);

        container.addMessageListener(matchSubscriber,           sportsMatchEventsTopic);
        container.addMessageListener(auctionSubscriber,         sportsAuctionEventsTopic);
        container.addMessageListener(feedSubscriber,            sportsFeedEventsTopic);
        container.addMessageListener(eventAuctionSubscriber,    eventAuctionTopic);
        container.addMessageListener(groupOrderSubscriber,      groupOrderTopic);
        container.addMessageListener(iotAlertsSubscriber,       iotAlertsTopic);
        container.addMessageListener(visitorDecisionSubscriber, visitorDecisionsTopic);
        container.addMessageListener(chatPresenceSubscriber,    chatPresenceTopic);
        container.addMessageListener(chatEventSubscriber,       chatEventsTopic);
        container.addMessageListener(stompBroadcastSubscriber,  stompBroadcastTopic);

        log.info("Initialized RedisMessageListenerContainer for channels: {}, {}, {}, {}, {}, {}, {}, {}, {}, {}",
                MATCH_EVENTS_CHANNEL, AUCTION_EVENTS_CHANNEL, FEED_EVENTS_CHANNEL,
                EVENT_AUCTION_CHANNEL, GROUP_ORDER_CHANNEL, IOT_ALERTS_CHANNEL, VISITOR_DECISIONS_CHANNEL,
                CHAT_PRESENCE_CHANNEL, CHAT_EVENTS_CHANNEL, STOMP_BROADCAST_CHANNEL);
        return container;
    }
}
