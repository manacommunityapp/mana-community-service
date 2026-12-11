package com.manacommunity.api.sports.dto;

import java.time.LocalDateTime;

public record SportsAuctionActionResponse(
        Long id,
        String action,
        Long playerId,
        String playerName,
        Long teamId,
        String teamName,
        Long amount,
        String performedBy,
        String notes,
        LocalDateTime loggedAt
) {}
