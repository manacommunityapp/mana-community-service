package com.manacommunity.api.sports.dto;

public record SportsAuctionStatsResponse(
    long totalPlayers,
    long soldPlayers,
    long queuedPlayers,
    long totalTeams,
    long totalBudget,
    long totalSpent,
    long passedPlayers,
    long sellingPlayers,
    long withdrawnPlayers,
    int maxSquadSize,
    int squadLimit,
    int basePrice,
    long remainingBudget
) {
    public SportsAuctionStatsResponse(
        long totalPlayers,
        long soldPlayers,
        long queuedPlayers,
        long totalTeams,
        long totalBudget,
        long totalSpent
    ) {
        this(totalPlayers, soldPlayers, queuedPlayers, totalTeams, totalBudget, totalSpent,
             0L, 0L, 0L, 0, 0, 0, Math.max(0L, totalBudget - totalSpent));
    }
}
