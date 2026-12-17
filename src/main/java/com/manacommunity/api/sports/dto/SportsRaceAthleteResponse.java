package com.manacommunity.api.sports.dto;

/**
 * Someone who can be given a time in a race. {@code playerId} is null for an entrant that has a team
 * but no player record yet; recording a result for the team creates one.
 */
public record SportsRaceAthleteResponse(
    Long playerId,
    Long teamId,
    String name,
    String teamName
) {}
