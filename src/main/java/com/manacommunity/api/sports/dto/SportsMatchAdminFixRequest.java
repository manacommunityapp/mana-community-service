package com.manacommunity.api.sports.dto;

/**
 * Admin correction for a knockout match. All fields are optional and applied in this order:
 * 1) nextMatchId/nextSlot  - re-link where the winner advances
 * 2) resetResult           - clear result and remove the winner from the next round
 * 3) winnerTeamId          - record the winner and advance them
 */
public record SportsMatchAdminFixRequest(
        Long winnerTeamId,
        Boolean resetResult,
        Long nextMatchId,
        String nextSlot
) {}
