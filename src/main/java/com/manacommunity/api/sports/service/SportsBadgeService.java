package com.manacommunity.api.sports.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsFanBadge;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.repository.SportsFanBadgeRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SportsBadgeService {

    public record BadgeDto(
            String id,
            String name,
            String description,
            String emoji,
            String rarity,
            String category,
            boolean isEarned,
            LocalDateTime earnedAt
    ) {}

    public record SportStatDto(
            String sport,
            int matchesPlayed,
            int wins,
            int losses,
            int draws,
            double winRate,
            int tournaments,
            int trophies
    ) {}

    public record RecentMatchDto(
            Long matchId,
            String result,
            String sport,
            String date
    ) {}

    public record PlayerProfileDto(
            Long userId,
            String name,
            String flatNo,
            String profilePicUrl,
            List<SportStatDto> sportStats,
            List<BadgeDto> badges,
            double communityRating,
            int ratingCount,
            int totalMatches,
            int totalTrophies,
            List<RecentMatchDto> recentMatches
    ) {}

    private record BadgeDef(String id, String name, String description, String emoji, String rarity, String category) {}

    private static final List<BadgeDef> CATALOG = List.of(
            new BadgeDef("FIRST_STEP", "First Registration", "Registered for your first community sports event", "🏃", "common", "participation"),
            new BadgeDef("MULTI_SPORT", "All-Rounder", "Participated in 2 or more different sports", "🏅", "rare", "participation"),
            new BadgeDef("TOURNAMENT_REGULAR", "Tournament Regular", "Completed 5 or more tournament registrations", "🎯", "rare", "milestone"),
            new BadgeDef("TEAM_CAPTAIN", "Team Leader", "Captained or owned a tournament team", "👑", "rare", "achievement"),
            new BadgeDef("MATCH_WINNER", "Victory Lap", "Won a completed tournament match with your team", "🏆", "rare", "achievement"),
            new BadgeDef("MAN_OF_THE_MATCH", "Match MVP", "Earned Man of the Match honors", "⭐", "epic", "achievement"),
            new BadgeDef("FAN_PREDICTOR", "Super Fan", "Unlocked a Fan Zone prediction badge", "🔥", "common", "milestone"),
            new BadgeDef("COMMUNITY_LEGEND", "Community Legend", "10+ events joined and 3+ team match wins", "💎", "legendary", "milestone")
    );

    private final AppUserRepository userRepo;
    private final SportsEventRegistrationRepository regRepo;
    private final SportsAuctionTeamRepository teamRepo;
    private final SportsTournamentMatchRepository matchRepo;
    private final SportsFanBadgeRepository fanBadgeRepo;

    @Transactional(readOnly = true)
    public List<BadgeDto> getCatalog() {
        return CATALOG.stream()
                .map(b -> new BadgeDto(b.id(), b.name(), b.description(), b.emoji(), b.rarity(), b.category(), false, null))
                .toList();
    }

    @Transactional(readOnly = true)
    public PlayerProfileDto getPlayerProfile(Long userId) {
        AppUser user = userRepo.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));

        List<SportsEventRegistration> regs = regRepo.findByUserId(userId).stream()
                .filter(r -> r.getStatus() != SportsEventRegistration.RegistrationStatus.WITHDRAWN
                        && r.getStatus() != SportsEventRegistration.RegistrationStatus.REJECTED)
                .toList();

        Set<String> distinctSports = new HashSet<>();
        Map<String, Integer> tournamentsBySport = new LinkedHashMap<>();
        LocalDateTime earliestRegAt = null;

        for (SportsEventRegistration r : regs) {
            String sportName = (r.getEvent() != null && r.getEvent().getSport() != null && r.getEvent().getSport().getName() != null)
                    ? r.getEvent().getSport().getName().toUpperCase(Locale.ROOT)
                    : "CRICKET";
            distinctSports.add(sportName);
            tournamentsBySport.merge(sportName, 1, Integer::sum);
            if (r.getRegisteredAt() != null && (earliestRegAt == null || r.getRegisteredAt().isBefore(earliestRegAt))) {
                earliestRegAt = r.getRegisteredAt();
            }
        }

        List<SportsAuctionTeam> myTeams = teamRepo.findByOwnerUserIdOrCaptainUserId(userId, userId);
        Set<Long> myTeamIds = new HashSet<>();
        for (SportsAuctionTeam t : myTeams) {
            myTeamIds.add(t.getId());
        }

        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        List<SportsTournamentMatch> communityMatches = communityId != null
                ? matchRepo.findPageByCommunityId(communityId, PageRequest.of(0, 100)).getContent()
                : List.of();

        int wins = 0;
        int losses = 0;
        int momCount = 0;
        List<RecentMatchDto> recentMatches = new ArrayList<>();

        for (SportsTournamentMatch m : communityMatches) {
            if (m.getStatus() != MatchStatus.COMPLETED) continue;
            boolean inTeamA = m.getTeamA() != null && myTeamIds.contains(m.getTeamA().getId());
            boolean inTeamB = m.getTeamB() != null && myTeamIds.contains(m.getTeamB().getId());
            boolean isMom = m.getManOfMatch() != null && m.getManOfMatch().getUser() != null
                    && Objects.equals(m.getManOfMatch().getUser().getId(), userId);
            if (isMom) momCount++;
            if (!inTeamA && !inTeamB && !isMom) continue;

            boolean won = m.getWinner() != null && myTeamIds.contains(m.getWinner().getId());
            if (won) wins++;
            else losses++;

            String sport = (m.getConfig() != null && m.getConfig().getSport() != null && m.getConfig().getSport().getName() != null)
                    ? m.getConfig().getSport().getName().toUpperCase(Locale.ROOT)
                    : "CRICKET";
            if (recentMatches.size() < 10) {
                recentMatches.add(new RecentMatchDto(
                        m.getId(),
                        won ? "WON" : "PLAYED",
                        sport,
                        m.getCompletedAt() != null ? m.getCompletedAt().toString() : ""
                ));
            }
        }

        List<SportsFanBadge> fanBadges = communityId != null
                ? fanBadgeRepo.findByCommunityIdAndUserIdOrderByEarnedAtDesc(communityId, userId)
                : List.of();

        Map<String, LocalDateTime> earned = new HashMap<>();
        if (!regs.isEmpty()) earned.put("FIRST_STEP", earliestRegAt);
        if (distinctSports.size() >= 2) earned.put("MULTI_SPORT", earliestRegAt);
        if (regs.size() >= 5) earned.put("TOURNAMENT_REGULAR", earliestRegAt);
        if (!myTeams.isEmpty()) earned.put("TEAM_CAPTAIN", myTeams.get(0).getCreatedAt());
        if (wins >= 1) earned.put("MATCH_WINNER", LocalDateTime.now());
        if (momCount >= 1) earned.put("MAN_OF_THE_MATCH", LocalDateTime.now());
        if (!fanBadges.isEmpty()) earned.put("FAN_PREDICTOR", fanBadges.get(0).getEarnedAt());
        if (regs.size() >= 10 && wins >= 3) earned.put("COMMUNITY_LEGEND", LocalDateTime.now());

        List<BadgeDto> badges = CATALOG.stream()
                .map(b -> new BadgeDto(
                        b.id(), b.name(), b.description(), b.emoji(), b.rarity(), b.category(),
                        earned.containsKey(b.id()), earned.get(b.id())))
                .toList();

        final int finalWins = wins;
        final int finalLosses = losses;
        final int finalTotalMatches = wins + losses;
        double winRate = finalTotalMatches > 0 ? Math.round((finalWins * 1000.0) / finalTotalMatches) / 10.0 : 0.0;
        List<SportStatDto> sportStats = tournamentsBySport.entrySet().stream()
                .map(e -> new SportStatDto(e.getKey(), finalTotalMatches, finalWins, finalLosses, 0, winRate, e.getValue(), finalWins))
                .toList();

        return new PlayerProfileDto(
                user.getId(),
                user.getFullName() != null ? user.getFullName() : "Player",
                user.getFlatNo(),
                user.getProfilePicUrl(),
                sportStats,
                badges,
                0.0,
                0,
                finalTotalMatches,
                finalWins,
                recentMatches
        );
    }
}
