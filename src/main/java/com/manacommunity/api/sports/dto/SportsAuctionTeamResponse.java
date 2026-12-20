package com.manacommunity.api.sports.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class SportsAuctionTeamResponse {
    private Long id;
    private Long configId;
    private Long eventId;
    private String teamName;
    private String ownerName;
    private Long ownerUserId;
    private Long captainUserId;
    private String colorHex;
    private String logoUrl;
    private String emoji;
    private Long totalBudget;
    private Long remainingBudget;
    private Long reservedBudget;
    private Long availableBudget;
    private Long spent;
    private Integer rtmCardsRemaining;
    private Boolean captainNomination;
    private Boolean captainConfirmation;
    private LocalDateTime createdAt;
    private List<SportsAuctionTeamPlayerResponse> players;
    private long acquiredPlayers;
    private int maxSquadSize;
    private int squadLimit;
    private int playersNeeded;
    private int slotsRemaining;
    private long reservedForMinSquad;
    private long maxBidAllowed;
    private boolean canBid;
}
