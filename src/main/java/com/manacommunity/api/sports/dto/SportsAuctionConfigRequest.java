package com.manacommunity.api.sports.dto;

import jakarta.validation.constraints.*;

public record SportsAuctionConfigRequest(
    @NotNull Long sportId,
    Long eventId,
    @NotBlank String seasonName,
    @NotBlank String auctionFormat,

    @NotNull @Min(2) @Max(20)  Integer totalTeams,
    @NotNull @Min(1)           Integer totalPlayers,
    @NotNull @Min(1000)        Long    budgetPerTeam,

    // Bidding rules — all configurable
    @NotNull @Min(100)         Integer basePrice,
    @NotNull @Min(100)         Integer bidIncrementDefault,
    @NotNull @Min(0)           Long    bidIncrementThreshold,
    @NotNull @Min(100)         Integer bidIncrementAbove,
    @NotNull @Min(10) @Max(6000)Integer bidTimerSeconds,

    Boolean     rtmEnabled,
    String      unsoldRule,

    java.util.List<String> categories,          // ["BATSMEN","BOWLERS","ALL_ROUNDERS"]
    java.util.List<String> committeeMembers,    // ["Ramesh","Sandeep","Chetan","Sunil"]

    /** Players every team must have before any team may buy more. 0 turns it off; null leaves it as is. */
    @Min(0) Integer squadLimit
) {}
