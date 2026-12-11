package com.manacommunity.api.sports.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class SportsAuctionPlayerRequest {

    @NotBlank
    private String playerName;
    private Long configId;
    private Long userId;
    @NotBlank
    private String category;

    private String playerRole;

    @Min(1)
    private Integer age;

    @NotNull
    @Min(0)
    private Integer basePrice;

    // Optional stats mapping
    private Integer matches;
    private Integer innings;
    private Integer runs;
    private Integer wickets;
    private Double strikeRate;
    private Double economy;
    private Double avgScore;
    private String bestBowling;
    private String cricHeroesUrl;

    /** Free-text stats/notes for sports that don't use the cricket-specific fields above. */
    private String notes;
}
