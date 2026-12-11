package com.manacommunity.api.sports.dto;

public record SportsAuctionUndoResponse(
        Long undoLogId,
        Long undoneLogId,
        String undoneAction,
        Long playerId,
        String playerName,
        Long rtmTeamId,
        boolean rtmCardRestored,
        PlayerWithBidResponse currentPlayer) {
}
