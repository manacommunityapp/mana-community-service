package com.manacommunity.api.sports.dto;

/** One person of an auction squad, for the organiser's team export. */
public record SportsAuctionTeamContactResponse(
        Long playerId,
        String name,
        String flatNumber,
        String phone,
        boolean captain
) {
}
