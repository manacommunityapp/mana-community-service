package com.manacommunity.api.sports.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** An organiser assigns a player straight to a team at an entered amount, without bidding. */
public record AssignPlayerRequest(
    @NotNull Long playerId,
    @NotNull Long teamId,
    @NotNull @Min(1) Long amount
) {}
