package com.manacommunity.api.sports.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.PublicTournamentDtos.*;
import com.manacommunity.api.sports.dto.SportsAuctionActionResponse;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class PublicSportsTournamentService {

    private static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private record CachedMicrosite(PublicTournamentMicrositeResponse payload, Instant expiresAt) {}

    private final Map<Long, CachedMicrosite> micrositeCache = new ConcurrentHashMap<>();

    private final SportsTournamentRepository tournamentRepo;
    private final SportsTournamentConfigRepository configRepo;
    private final SportsTournamentMatchRepository matchRepo;
    private final SportsAuctionConfigRepository auctionConfigRepo;
    private final SportsAuctionService auctionService;
    private final SportsAuctionTeamService auctionTeamService;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public PublicTournamentMicrositeResponse getMicrosite(Long tournamentId) {
        CachedMicrosite cached = micrositeCache.get(tournamentId);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.payload();
        }

        SportsTournament tournament = resolveTournament(tournamentId);
        Long resolvedTournamentId = tournament.getId();

        List<SportsEvent> events = tournament.getSportsEvents() != null ? tournament.getSportsEvents() : List.of();
        List<Long> eventIds = events.stream().map(SportsEvent::getId).toList();
        List<SportsTournamentConfig> configs = eventIds.isEmpty()
                ? List.of()
                : configRepo.findByEventIdIn(eventIds);

        // Fallback if caller passed a configId directly
        if (configs.isEmpty()) {
            configRepo.findById(tournamentId).ifPresent(c -> {});
        }

        List<PublicConfigSummary> configSummaries = new ArrayList<>();
        List<PublicMatchDto> allMatches = new ArrayList<>();
        List<PublicStandingRow> allStandings = new ArrayList<>();
        List<PublicAuctionTeamDto> allTeams = new ArrayList<>();
        List<PublicAuctionPlayerDto> allPlayers = new ArrayList<>();
        List<SportsAuctionActionResponse> allHistory = new ArrayList<>();
        Set<Long> seenAuctionConfigIds = new HashSet<>();

        for (SportsTournamentConfig cfg : configs) {
            Long eventId = cfg.getEvent() != null ? cfg.getEvent().getId() : null;
            Long auctionConfigId = eventId != null
                    ? auctionConfigRepo.findByEventId(eventId).map(SportsAuctionConfig::getId).orElse(null)
                    : null;

            String sportName = cfg.getSport() != null ? cfg.getSport().getName() : "Sports";
            String sportIcon = cfg.getSport() != null ? cfg.getSport().getIcon() : null;

            configSummaries.add(new PublicConfigSummary(
                    cfg.getId(), eventId, cfg.getTournamentName(), sportName, sportIcon, auctionConfigId));

            List<SportsTournamentMatch> cfgMatches = matchRepo.findByConfigIdOrderByScheduledAt(cfg.getId())
                    .stream()
                    .filter(m -> m.getStatus() != MatchStatus.DRAFT)
                    .toList();

            for (SportsTournamentMatch m : cfgMatches) {
                allMatches.add(toPublicMatch(m, cfg.getTournamentName(), sportName));
            }
            allStandings.addAll(computeStandings(cfg.getId(), cfgMatches));

            if (auctionConfigId != null && seenAuctionConfigIds.add(auctionConfigId)) {
                try {
                    for (SportsAuctionTeam t : auctionTeamService.getTeams(auctionConfigId)) {
                        allTeams.add(new PublicAuctionTeamDto(
                                t.getId(), t.getTeamName(), t.getOwnerName(), t.getColorHex(),
                                t.getTotalBudget(), t.getRemainingBudget(), t.getSpent()));
                    }
                    for (SportsAuctionPlayer p : auctionService.getPlayers(auctionConfigId, null, null)) {
                        allPlayers.add(new PublicAuctionPlayerDto(
                                p.getId(),
                                p.getPlayerName(),
                                p.getPlayerRole() != null ? p.getPlayerRole() : p.getCategory(),
                                p.getStatus() != null ? p.getStatus().name() : "AVAILABLE",
                                p.getBasePrice() != null ? p.getBasePrice().longValue() : null,
                                p.getSoldPrice(),
                                p.getAssignedTeam() != null ? p.getAssignedTeam().getId() : null,
                                p.getAssignedTeam() != null ? p.getAssignedTeam().getTeamName() : null));
                    }
                    allHistory.addAll(auctionService.getActionHistory(auctionConfigId));
                } catch (Exception ex) {
                    log.debug("Skipping auction projection for configId={}: {}", auctionConfigId, ex.getMessage());
                }
            }
        }

        List<PublicSponsorDto> sponsors = tournament.getSponsors() == null ? List.of()
                : tournament.getSponsors().stream()
                .map(s -> new PublicSponsorDto(
                        s.getId(),
                        s.getName(),
                        s.getCategory() != null ? s.getCategory() : "PARTNER",
                        null,
                        s.getUrl(),
                        null))
                .toList();

        PublicTournamentMicrositeResponse response = new PublicTournamentMicrositeResponse(
                resolvedTournamentId,
                tournament.getName(),
                tournament.getDescription(),
                tournament.getBannerImage(),
                tournament.getCommunity() != null ? tournament.getCommunity().getName() : "Community",
                tournament.getEventDateStart(),
                tournament.getEventDateEnd(),
                tournament.getTotalPrizePool(),
                parsePrizeBreakdown(tournament.getPrizeBreakdownJson()),
                sponsors,
                configSummaries,
                allMatches,
                allStandings,
                allTeams,
                allPlayers,
                allHistory,
                LocalDateTime.now()
        );

        micrositeCache.put(tournamentId, new CachedMicrosite(response, Instant.now().plus(CACHE_TTL)));
        return response;
    }

    @Transactional(readOnly = true)
    public PublicMatchDetailResponse getPublicMatch(Long matchId) {
        SportsTournamentMatch m = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        if (m.getStatus() == MatchStatus.DRAFT) {
            throw new ResourceNotFoundException("Match", matchId);
        }

        SportsTournamentConfig cfg = m.getConfig();
        SportsTournament tournament = (cfg != null && cfg.getEvent() != null)
                ? cfg.getEvent().getTournament() : null;

        Long tournamentId = tournament != null ? tournament.getId() : (cfg != null ? cfg.getId() : null);
        String tournamentName = tournament != null
                ? tournament.getName()
                : (cfg != null ? cfg.getTournamentName() : "Tournament");
        String communityName = m.getCommunity() != null ? m.getCommunity().getName() : "Community";
        String sportName = (cfg != null && cfg.getSport() != null) ? cfg.getSport().getName() : "Sports";

        List<PublicSponsorDto> sponsors = (tournament != null && tournament.getSponsors() != null)
                ? tournament.getSponsors().stream()
                .map(s -> new PublicSponsorDto(
                        s.getId(), s.getName(),
                        s.getCategory() != null ? s.getCategory() : "PARTNER",
                        null, s.getUrl(), null))
                .toList()
                : List.of();

        return new PublicMatchDetailResponse(
                tournamentId,
                tournamentName,
                communityName,
                toPublicMatch(m, cfg != null ? cfg.getTournamentName() : tournamentName, sportName),
                sponsors
        );
    }

    @Transactional
    public PrizeBreakdownDto updateTournamentPrizes(Long tournamentId, UpdateTournamentPrizesRequest req) {
        SportsTournament tournament = tournamentRepo.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", tournamentId));
        tournament.setTotalPrizePool(req.totalPrizePool());
        if (req.prizeBreakdown() != null) {
            try {
                tournament.setPrizeBreakdownJson(objectMapper.writeValueAsString(req.prizeBreakdown()));
            } catch (Exception e) {
                throw new IllegalArgumentException("Invalid prizeBreakdown format", e);
            }
        } else {
            tournament.setPrizeBreakdownJson(null);
        }
        tournamentRepo.save(tournament);
        micrositeCache.remove(tournamentId);
        return req.prizeBreakdown();
    }

    private SportsTournament resolveTournament(Long id) {
        return tournamentRepo.findById(id)
                .orElseGet(() -> configRepo.findById(id)
                        .map(SportsTournamentConfig::getEvent)
                        .filter(Objects::nonNull)
                        .map(SportsEvent::getTournament)
                        .orElseThrow(() -> new ResourceNotFoundException("Tournament", id)));
    }

    private PrizeBreakdownDto parsePrizeBreakdown(String json) {
        if (json == null || json.isBlank()) {
            return new PrizeBreakdownDto(null, null, null, List.of());
        }
        try {
            return objectMapper.readValue(json, PrizeBreakdownDto.class);
        } catch (Exception e) {
            return new PrizeBreakdownDto(null, null, null, List.of());
        }
    }

    private PublicMatchDto toPublicMatch(SportsTournamentMatch m, String tournamentName, String sportName) {
        String teamA = m.getTeamA() != null ? m.getTeamA().getTeamName()
                : (m.getPlaceholderTeamA() != null ? m.getPlaceholderTeamA() : "Team A");
        String teamB = m.getTeamB() != null ? m.getTeamB().getTeamName()
                : (m.getPlaceholderTeamB() != null ? m.getPlaceholderTeamB() : "Team B");
        String roundLabel = m.getRound() != null ? m.getRound().name().replace('_', ' ') : "Match";
        String venueName = m.getVenue() != null ? m.getVenue().getName() : null;

        return new PublicMatchDto(
                m.getId(),
                m.getConfig() != null ? m.getConfig().getId() : null,
                tournamentName,
                sportName,
                roundLabel,
                m.getTeamA() != null ? m.getTeamA().getId() : null,
                teamA,
                m.getTeamB() != null ? m.getTeamB().getId() : null,
                teamB,
                m.getScoreTeamA(),
                m.getScoreTeamB(),
                m.getWinnerName(),
                m.getStatus().name(),
                m.getScheduledAt(),
                venueName,
                m.getMatchSummary()
        );
    }

    private List<PublicStandingRow> computeStandings(Long configId, List<SportsTournamentMatch> matches) {
        Map<String, int[]> table = new LinkedHashMap<>();
        for (SportsTournamentMatch m : matches) {
            if (m.getStatus() != MatchStatus.COMPLETED && m.getStatus() != MatchStatus.FORFEITED
                    && m.getStatus() != MatchStatus.WALKOVER) {
                continue;
            }
            String a = m.getTeamA() != null ? m.getTeamA().getTeamName() : m.getPlaceholderTeamA();
            String b = m.getTeamB() != null ? m.getTeamB().getTeamName() : m.getPlaceholderTeamB();
            if (a == null || b == null) continue;

            int[] sa = table.computeIfAbsent(a, k -> new int[5]);
            int[] sb = table.computeIfAbsent(b, k -> new int[5]);
            sa[0]++; // played
            sb[0]++;

            String winner = m.getWinnerName();
            if (winner != null && winner.equalsIgnoreCase(a)) {
                sa[1]++; sa[4] += 2;
                sb[2]++;
            } else if (winner != null && winner.equalsIgnoreCase(b)) {
                sb[1]++; sb[4] += 2;
                sa[2]++;
            } else {
                sa[3]++; sa[4] += 1;
                sb[3]++; sb[4] += 1;
            }
        }
        return table.entrySet().stream()
                .map(e -> new PublicStandingRow(
                        configId, e.getKey(),
                        e.getValue()[0], e.getValue()[1], e.getValue()[2], e.getValue()[3], e.getValue()[4]))
                .sorted(Comparator.comparingInt(PublicStandingRow::points).reversed()
                        .thenComparingInt(PublicStandingRow::won).reversed())
                .toList();
    }
}
