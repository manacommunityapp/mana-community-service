package com.manacommunity.api.sports.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class PublicTournamentDtos {

    private PublicTournamentDtos() {}

    public record PrizeAwardItem(
            String title,
            String amount,
            String recipient
    ) {}

    public record PrizeBreakdownDto(
            String champion,
            String runnerUp,
            String thirdPlace,
            List<PrizeAwardItem> individualAwards
    ) {}

    public record PublicSponsorDto(
            Long id,
            String name,
            String tier,
            String logoUrl,
            String websiteUrl,
            String tagline
    ) {}

    public record PublicConfigSummary(
            Long configId,
            Long eventId,
            String tournamentName,
            String sportName,
            String sportIcon,
            Long auctionConfigId
    ) {}

    public record PublicMatchDto(
            Long matchId,
            Long configId,
            String tournamentName,
            String sportName,
            String roundLabel,
            Long teamAId,
            String teamAName,
            Long teamBId,
            String teamBName,
            String scoreTeamA,
            String scoreTeamB,
            String winnerName,
            String status,
            LocalDateTime scheduledAt,
            String venueName,
            String matchSummary
    ) {}

    public record PublicStandingRow(
            Long configId,
            String teamName,
            int played,
            int won,
            int lost,
            int tied,
            int points
    ) {}

    public record PublicAuctionTeamDto(
            Long id,
            String teamName,
            String ownerName,
            String colorHex,
            Long totalBudget,
            Long remainingBudget,
            Long spent
    ) {}

    public record PublicAuctionPlayerDto(
            Long id,
            String name,
            String role,
            String status,
            Long basePrice,
            Long soldPrice,
            Long assignedTeamId,
            String assignedTeamName
    ) {}

    public record PublicTournamentMicrositeResponse(
            Long tournamentId,
            String name,
            String description,
            String bannerImage,
            String communityName,
            LocalDate eventDateStart,
            LocalDate eventDateEnd,
            BigDecimal totalPrizePool,
            PrizeBreakdownDto prizeBreakdown,
            List<PublicSponsorDto> sponsors,
            List<PublicConfigSummary> configs,
            List<PublicMatchDto> matches,
            List<PublicStandingRow> standings,
            List<PublicAuctionTeamDto> teams,
            List<PublicAuctionPlayerDto> auctionPlayers,
            List<SportsAuctionActionResponse> bidHistory,
            LocalDateTime cachedAt
    ) {}

    public record PublicMatchDetailResponse(
            Long tournamentId,
            String tournamentName,
            String communityName,
            PublicMatchDto match,
            List<PublicSponsorDto> sponsors
    ) {}

    public record UpdateTournamentPrizesRequest(
            BigDecimal totalPrizePool,
            PrizeBreakdownDto prizeBreakdown
    ) {}
}
