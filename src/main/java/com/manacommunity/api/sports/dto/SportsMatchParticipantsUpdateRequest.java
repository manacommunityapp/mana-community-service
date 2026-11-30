package com.manacommunity.api.sports.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;

public record SportsMatchParticipantsUpdateRequest(
        @NotNull Long teamAId,
        @NotNull Long teamBId,
        @NotBlank String scheduledAt
) {}
