package com.manacommunity.api.sports.dto;

public record SportsMatchParticipantsUpdateRequest(
        Long teamAId,
        Long teamBId,
        String scheduledAt,
        Boolean allowDuplicateInRound
) {
    public SportsMatchParticipantsUpdateRequest(Long teamAId, Long teamBId, String scheduledAt) {
        this(teamAId, teamBId, scheduledAt, Boolean.FALSE);
    }
}
