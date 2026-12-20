package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.dto.SportsAuctionBidResponse;
import com.manacommunity.api.sports.dto.SportsAuctionStatsResponse;
import com.manacommunity.api.sports.dto.PlayerWithBidResponse;
import com.manacommunity.platform.websocket.SportsAuctionRedisPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Slf4j
@Service
public class SportsAuctionWebSocketService {

    private final SimpMessagingTemplate messagingTemplate;
    private final SportsAuctionRedisPublisher redisPublisher;

    public SportsAuctionWebSocketService(
            @Autowired(required = false) SimpMessagingTemplate messagingTemplate,
            @Autowired(required = false) SportsAuctionRedisPublisher redisPublisher) {
        this.messagingTemplate = messagingTemplate;
        this.redisPublisher = redisPublisher;
    }

    public record AuctionEvent(String type, Object payload, LocalDateTime timestamp) {
        public AuctionEvent(String type, Object payload) {
            this(type, payload, LocalDateTime.now());
        }
    }

    public void broadcastBid(Long configId, SportsAuctionBidResponse bid) {
        send(configId, new AuctionEvent("BID_PLACED", bid));
    }

    public void broadcastBidEdited(Long configId, SportsAuctionBidResponse bid) {
        send(configId, new AuctionEvent("BID_EDITED", bid));
    }

    public void broadcastPlayerPicked(Long configId, PlayerWithBidResponse player) {
        send(configId, new AuctionEvent("PLAYER_PICKED", player));
    }

    public void broadcastPlayerSold(Long configId, PlayerSoldPayload payload) {
        send(configId, new AuctionEvent("PLAYER_SOLD", payload));
    }

    public void broadcastSaleUpdated(Long configId, PlayerSaleUpdatedPayload payload) {
        send(configId, new AuctionEvent("PLAYER_SALE_UPDATED", payload));
    }

    public void broadcastSaleReverted(Long configId, PlayerSaleRevertedPayload payload) {
        send(configId, new AuctionEvent("PLAYER_SALE_REVERTED", payload));
    }

    public void broadcastPlayerPassed(Long configId, PlayerPassedPayload payload) {
        send(configId, new AuctionEvent("PLAYER_PASSED", payload));
    }

    public void broadcastPlayerWithdrawn(Long configId, PlayerWithdrawnPayload payload) {
        send(configId, new AuctionEvent("PLAYER_WITHDRAWN", payload));
    }

    public void broadcastPlayerUndone(Long configId, PlayerUndoPayload payload) {
        send(configId, new AuctionEvent("PLAYER_UNDONE", payload));
    }

    public void broadcastAuctionReset(Long configId, AuctionResetPayload payload) {
        send(configId, new AuctionEvent("AUCTION_RESET", payload));
    }

    public void broadcastStatusChange(Long configId, String oldStatus, String newStatus) {
        send(configId, new AuctionEvent("STATUS_CHANGED",
                new StatusChangePayload(configId, oldStatus, newStatus)));
    }

    private void send(Long configId, AuctionEvent event) {
        if (redisPublisher != null) {
            redisPublisher.publishEvent(configId, event);
            return;
        }

        if (messagingTemplate == null) {
            log.trace("SimpMessagingTemplate unavailable; skipping STOMP broadcast for auction {}", configId);
            return;
        }
        String destination = "/topic/auction/" + configId;
        try {
            messagingTemplate.convertAndSend("/topic/sports-auction/" + configId, event);
            messagingTemplate.convertAndSend(destination, event);
            log.debug("STOMP broadcast to {} and /topic/sports-auction/{}: type={}", destination, configId, event.type());
        } catch (Exception ex) {
            log.error("STOMP broadcast failed to {}: type={}, error={}", destination, event.type(), ex.getMessage(), ex);
        }
    }

    public record PlayerSoldPayload(Long playerId, String playerName, Long teamId,
                                     String teamName, Long soldPrice,
                                     String category, String playerRole) {}

    public record PlayerSaleUpdatedPayload(Long playerId, String playerName,
                                           Long previousTeamId, String previousTeamName, Long previousPrice,
                                           Long teamId, String teamName, Long soldPrice) {}

    public record PlayerSaleRevertedPayload(Long playerId, String playerName,
                                            Long previousTeamId, String previousTeamName, Long refundedAmount,
                                            int queueOrder) {}

    public record PlayerPassedPayload(Long playerId, String playerName, String newStatus,
                                       int queueOrder) {}

    public record PlayerWithdrawnPayload(Long playerId, String playerName, Long teamId,
                                          String teamName, Long refundAmount, boolean wasSold) {}

    public record PlayerUndoPayload(Long undoLogId, Long undoneLogId, String undoneAction,
                                    Long playerId, String playerName, Long rtmTeamId,
                                    boolean rtmCardRestored, PlayerWithBidResponse currentPlayer) {}

    public record AuctionResetPayload(Long configId, String status, int playerCount,
                                      int bidCount, int teamCount) {}

    public record StatusChangePayload(Long configId, String oldStatus, String newStatus) {}
}
