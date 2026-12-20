package com.manacommunity.api.sports.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request to correct an existing recorded delivery (score, extras, batter/bowler, wicket, or note).
 */
public record EditBallRequest(
    @NotNull Integer inningsNumber,
    Long batsmanId,
    Long nonStrikerId,
    Long bowlerId,
    Integer runsScored,
    Boolean isBoundary,
    Boolean isSix,
    String extrasType,
    Integer extrasRuns,
    Boolean isWicket,
    String dismissalType,
    Long dismissedPlayerId,
    Long fielderId,
    String commentary,
    @NotBlank @Size(min = 3, max = 500) String reason,
    Long expectedVersion,
    Long fencingToken
) {}
