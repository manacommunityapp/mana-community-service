package com.manacommunity.api.sports.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.SportsFanDtos.*;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsFanBadge;
import com.manacommunity.api.sports.model.SportsFanPick;
import com.manacommunity.api.sports.model.SportsFanStats;
import com.manacommunity.api.sports.model.SportsMatchPoll;
import com.manacommunity.api.sports.model.SportsMatchPollVote;
import com.manacommunity.api.sports.repository.SportsFanBadgeRepository;
import com.manacommunity.api.sports.repository.SportsFanPickRepository;
import com.manacommunity.api.sports.repository.SportsFanStatsRepository;
import com.manacommunity.api.sports.repository.SportsMatchPollRepository;
import com.manacommunity.api.sports.repository.SportsMatchPollVoteRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsFanPicksService {

    public static final int WEEKLY_POWER_PICK_LIMIT = 3;
    public static final int BASE_WIN_POINTS = 10;
    public static final int PLAYER_PICK_BONUS = 5;
    public static final int SCORE_CALL_BONUS = 5;
    public static final int POWER_PICK_MULTIPLIER = 2;
    public static final int STREAK_BONUS_POINTS = 5;

    private static final Set<MatchStatus> OPEN_FOR_PICKS = EnumSet.of(
            MatchStatus.PUBLISHED,
            MatchStatus.SCHEDULED,
            MatchStatus.CONFIRMED,
            MatchStatus.CHECK_IN_OPEN,
            MatchStatus.RESCHEDULED
    );

    private static final Set<MatchStatus> COMPLETED_STATUSES = EnumSet.of(
            MatchStatus.COMPLETED,
            MatchStatus.FORFEITED,
            MatchStatus.WALKOVER
    );

    private static final Set<MatchStatus> VOID_STATUSES = EnumSet.of(
            MatchStatus.CANCELLED,
            MatchStatus.ABANDONED,
            MatchStatus.NO_RESULT
    );

    private record BadgeDef(String code, String name, String description, String icon, String rarity) {}

    private static final List<BadgeDef> BADGE_CATALOG = List.of(
            new BadgeDef("FIRST_PICK", "First Call", "Submitted your first match prediction", "🎯", "common"),
            new BadgeDef("FIRST_WIN", "Sharp Eye", "Won your first match prediction", "✨", "common"),
            new BadgeDef("HOT_STREAK_3", "On Fire", "Reached a 3-match prediction win streak", "🔥", "rare"),
            new BadgeDef("POWER_PLAYER", "Power Surge", "Won a 2x Power Pick prediction", "⚡", "rare"),
            new BadgeDef("STREAK_5", "Unstoppable", "Reached a 5-match prediction win streak", "🚀", "epic"),
            new BadgeDef("ORACLE_10", "Community Oracle", "Scored 10 or more correct predictions", "🔮", "epic"),
            new BadgeDef("SWEEP_3", "Hat-Trick Sweep", "Won 3 or more predictions on the same day", "🏆", "rare"),
            new BadgeDef("CENTURION_100", "Fan Legend", "Earned 100+ Fan Zone points", "👑", "legendary")
    );

    private final SportsFanPickRepository pickRepo;
    private final SportsFanStatsRepository statsRepo;
    private final SportsFanBadgeRepository badgeRepo;
    private final SportsMatchPollRepository pollRepo;
    private final SportsMatchPollVoteRepository pollVoteRepo;
    private final SportsTournamentMatchRepository matchRepo;
    private final AppUserRepository userRepo;
    private final ObjectMapper objectMapper;

    @PersistenceContext
    private EntityManager em;

    @Transactional
    public List<FanMatchCardResponse> getMatchPicksFeed(Long communityId, Long userId, String filter) {
        return getMatchPicksFeed(communityId, userId, filter, "CRICKET");
    }

    @Transactional
    public List<FanMatchCardResponse> getMatchPicksFeed(Long communityId, Long userId, String filter, String sportScope) {
        reconcilePendingPicksForCommunity(communityId);

        List<SportsTournamentMatch> matches = matchRepo
                .findPageByCommunityId(communityId, PageRequest.of(0, 60))
                .getContent();

        String normalizedFilter = filter == null ? "ALL" : filter.trim().toUpperCase(Locale.ROOT);
        String normalizedSport = sportScope == null ? "CRICKET" : sportScope.trim().toUpperCase(Locale.ROOT);
        List<SportsTournamentMatch> filtered = matches.stream()
                .filter(m -> m.getStatus() != MatchStatus.DRAFT
                        && m.getStatus() != MatchStatus.BYE
                        && m.getStatus() != MatchStatus.AUTO_ADVANCED)
                .filter(m -> {
                    if ("ALL".equals(normalizedSport)) return true;
                    String sName = (m.getConfig() != null && m.getConfig().getSport() != null && m.getConfig().getSport().getName() != null)
                            ? m.getConfig().getSport().getName().toUpperCase(Locale.ROOT)
                            : "";
                    return sName.contains(normalizedSport);
                })
                .filter(m -> switch (normalizedFilter) {
                    case "OPEN", "UPCOMING" -> isMatchPickable(m);
                    case "LIVE" -> m.getStatus() == MatchStatus.LIVE || m.getStatus() == MatchStatus.IN_PROGRESS;
                    case "COMPLETED", "RESULTS" -> COMPLETED_STATUSES.contains(m.getStatus());
                    default -> true;
                })
                .sorted(Comparator
                        .comparingInt((SportsTournamentMatch m) -> isMatchPickable(m) ? 0
                                : (m.getStatus() == MatchStatus.LIVE || m.getStatus() == MatchStatus.IN_PROGRESS) ? 1 : 2)
                        .thenComparing(SportsTournamentMatch::getScheduledAt,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (filtered.isEmpty()) {
            return List.of();
        }

        List<Long> matchIds = filtered.stream().map(SportsTournamentMatch::getId).toList();
        Map<Long, List<SportsFanPick>> picksByMatch = pickRepo.findByMatchIdIn(matchIds).stream()
                .collect(Collectors.groupingBy(SportsFanPick::getMatchId));
        Map<Long, SportsMatchPoll> pollsByMatch = pollRepo.findByMatchIdIn(matchIds).stream()
                .collect(Collectors.toMap(SportsMatchPoll::getMatchId, p -> p, (a, b) -> a));
        Map<Long, List<SportsMatchPollVote>> pollVotesByMatch = pollVoteRepo.findByMatchIdIn(matchIds).stream()
                .collect(Collectors.groupingBy(SportsMatchPollVote::getMatchId));

        return filtered.stream().map(m -> {
            List<SportsFanPick> matchPicks = picksByMatch.getOrDefault(m.getId(), List.of());
            int teamAPicks = (int) matchPicks.stream().filter(p -> "TEAM_A".equals(p.getPickedSide())).count();
            int teamBPicks = (int) matchPicks.stream().filter(p -> "TEAM_B".equals(p.getPickedSide())).count();
            int total = teamAPicks + teamBPicks;
            int teamAPct = total == 0 ? 50 : Math.round((teamAPicks * 100f) / total);
            int teamBPct = total == 0 ? 50 : 100 - teamAPct;
            int powerCount = (int) matchPicks.stream().filter(SportsFanPick::isPowerPick).count();

            SportsFanPick mine = matchPicks.stream()
                    .filter(p -> Objects.equals(p.getUserId(), userId))
                    .findFirst()
                    .orElse(null);

            String teamAName = resolveTeamAName(m);
            String teamBName = resolveTeamBName(m);
            String tournamentName = m.getConfig() != null ? m.getConfig().getTournamentName() : "Tournament";
            String sportName = (m.getConfig() != null && m.getConfig().getSport() != null)
                    ? m.getConfig().getSport().getName() : "Sports";
            String sportIcon = (m.getConfig() != null && m.getConfig().getSport() != null)
                    ? m.getConfig().getSport().getIcon() : null;
            String roundLabel = m.getRound() != null ? m.getRound().name().replace('_', ' ') : "Match";

            MatchPollResponse matchPoll = buildMatchPollResponse(
                    pollsByMatch.get(m.getId()),
                    pollVotesByMatch.getOrDefault(m.getId(), List.of()),
                    teamAName,
                    teamBName,
                    userId
            );

            return new FanMatchCardResponse(
                    m.getId(),
                    tournamentName,
                    sportName,
                    sportIcon,
                    roundLabel,
                    m.getTeamA() != null ? m.getTeamA().getId() : null,
                    teamAName,
                    m.getTeamB() != null ? m.getTeamB().getId() : null,
                    teamBName,
                    m.getScheduledAt(),
                    m.getStatus().name(),
                    resolveWinningSide(m),
                    m.getWinnerName(),
                    m.getScoreTeamA(),
                    m.getScoreTeamB(),
                    total,
                    teamAPicks,
                    teamBPicks,
                    teamAPct,
                    teamBPct,
                    powerCount,
                    isMatchPickable(m),
                    mine != null ? toPickResponse(mine, m) : null,
                    matchPoll
            );
        }).toList();
    }

    @Transactional
    public FanPickResponse submitPick(Long userId, Long communityId, FanPickRequest request) {
        SportsTournamentMatch match = matchRepo.findById(request.matchId())
                .orElseThrow(() -> new ResourceNotFoundException("Match", request.matchId()));

        Long matchCommunityId = match.getCommunity() != null
                ? match.getCommunity().getId()
                : (match.getConfig() != null && match.getConfig().getCommunity() != null
                        ? match.getConfig().getCommunity().getId() : null);
        if (matchCommunityId != null && !Objects.equals(matchCommunityId, communityId)) {
            throw new IllegalArgumentException("Match does not belong to your community");
        }
        if (!isMatchPickable(match)) {
            throw new IllegalStateException("Predictions are closed for this match");
        }

        String side = request.pickedSide().trim().toUpperCase(Locale.ROOT);
        if (!"TEAM_A".equals(side) && !"TEAM_B".equals(side)) {
            throw new IllegalArgumentException("pickedSide must be TEAM_A or TEAM_B");
        }

        SportsFanPick existing = pickRepo.findByMatchIdAndUserId(match.getId(), userId).orElse(null);

        if (request.powerPick() && (existing == null || !existing.isPowerPick())) {
            long usedThisWeek = countPowerPicksLast7Days(communityId, userId);
            if (usedThisWeek >= WEEKLY_POWER_PICK_LIMIT) {
                throw new IllegalStateException(
                        "Weekly Power Pick limit reached (" + WEEKLY_POWER_PICK_LIMIT + " per 7 days)");
            }
        }

        Long teamId = "TEAM_A".equals(side)
                ? (match.getTeamA() != null ? match.getTeamA().getId() : null)
                : (match.getTeamB() != null ? match.getTeamB().getId() : null);
        String teamName = "TEAM_A".equals(side) ? resolveTeamAName(match) : resolveTeamBName(match);

        SportsFanPick pick = existing != null ? existing : SportsFanPick.builder()
                .communityId(communityId)
                .matchId(match.getId())
                .userId(userId)
                .status("PENDING")
                .pointsAwarded(0)
                .build();

        pick.setPickedSide(side);
        pick.setPickedTeamId(teamId);
        pick.setPickedTeamName(teamName);
        pick.setPowerPick(request.powerPick());
        pick.setPlayerPick(trimToNull(request.playerPick(), 200));
        pick.setScoreCall(trimToNull(request.scoreCall(), 80));
        pick.setPollAnswer(trimToNull(request.pollAnswer(), 200));

        SportsFanPick saved = pickRepo.save(pick);

        if (saved.getPollAnswer() != null && !saved.getPollAnswer().isBlank()) {
            SportsMatchPollVote vote = pollVoteRepo.findByMatchIdAndUserId(match.getId(), userId)
                    .orElseGet(() -> SportsMatchPollVote.builder()
                            .communityId(communityId)
                            .matchId(match.getId())
                            .userId(userId)
                            .build());
            vote.setSelectedOption(saved.getPollAnswer());
            pollVoteRepo.save(vote);
        }

        // Ensure stats row exists and award FIRST_PICK badge immediately
        SportsFanStats stats = getOrCreateStats(communityId, userId);
        List<SportsFanPick> allUserPicks = pickRepo.findByCommunityIdAndUserIdOrderByCreatedAtDesc(communityId, userId);
        stats.setTotalPicks(allUserPicks.size());
        stats.setPowerPicksUsed((int) allUserPicks.stream().filter(SportsFanPick::isPowerPick).count());
        statsRepo.save(stats);

        awardBadgeIfMissing(communityId, userId, "FIRST_PICK");

        return toPickResponse(saved, match);
    }

    @Transactional(readOnly = true)
    public FanPickResponse getMyPickForMatch(Long userId, Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        return pickRepo.findByMatchIdAndUserId(matchId, userId)
                .map(pick -> toPickResponse(pick, match))
                .orElse(null);
    }

    @Transactional
    public void withdrawPick(Long userId, Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        if (!isMatchPickable(match)) {
            throw new IllegalStateException("Cannot withdraw prediction after match has started");
        }
        SportsFanPick pick = pickRepo.findByMatchIdAndUserId(matchId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("FanPick", matchId));
        Long communityId = pick.getCommunityId();
        pickRepo.delete(pick);

        SportsFanStats stats = getOrCreateStats(communityId, userId);
        List<SportsFanPick> remaining = pickRepo.findByCommunityIdAndUserIdOrderByCreatedAtDesc(communityId, userId);
        stats.setTotalPicks(remaining.size());
        stats.setPowerPicksUsed((int) remaining.stream().filter(SportsFanPick::isPowerPick).count());
        statsRepo.save(stats);
    }

    @Transactional
    public MatchPollResponse upsertMatchPoll(Long communityId, Long matchId, Long userId, MatchPollUpsertRequest request) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));

        List<String> cleanOptions = request.options().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .limit(6)
                .toList();
        if (cleanOptions.size() < 2) {
            throw new IllegalArgumentException("A match poll must have at least 2 distinct options");
        }

        SportsMatchPoll poll = pollRepo.findByMatchId(matchId)
                .orElseGet(() -> SportsMatchPoll.builder()
                        .communityId(communityId)
                        .matchId(matchId)
                        .createdBy(userId)
                        .build());
        poll.setQuestion(trimToNull(request.question(), 255));
        try {
            poll.setOptionsJson(objectMapper.writeValueAsString(cleanOptions));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize poll options", e);
        }
        SportsMatchPoll saved = pollRepo.save(poll);
        List<SportsMatchPollVote> votes = pollVoteRepo.findByMatchId(matchId);
        return buildMatchPollResponse(saved, votes, resolveTeamAName(match), resolveTeamBName(match), userId);
    }

    @Transactional
    public MatchPollResponse voteMatchPoll(Long communityId, Long matchId, Long userId, String selectedOption) {
        SportsTournamentMatch match = matchRepo.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        if (!isMatchPickable(match)) {
            throw new IllegalStateException("Match poll is closed after match start");
        }

        SportsMatchPoll poll = pollRepo.findByMatchId(matchId).orElse(null);
        List<String> validOptions = resolvePollOptions(poll, resolveTeamAName(match), resolveTeamBName(match));
        String matchedOption = validOptions.stream()
                .filter(o -> o.equalsIgnoreCase(selectedOption.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Invalid poll option: " + selectedOption));

        SportsMatchPollVote vote = pollVoteRepo.findByMatchIdAndUserId(matchId, userId)
                .orElseGet(() -> SportsMatchPollVote.builder()
                        .communityId(communityId)
                        .matchId(matchId)
                        .userId(userId)
                        .build());
        vote.setSelectedOption(matchedOption);
        pollVoteRepo.save(vote);

        // Keep existing fan pick's pollAnswer synced if present
        pickRepo.findByMatchIdAndUserId(matchId, userId).ifPresent(pick -> {
            pick.setPollAnswer(matchedOption);
            pickRepo.save(pick);
        });

        List<SportsMatchPollVote> votes = pollVoteRepo.findByMatchId(matchId);
        return buildMatchPollResponse(poll, votes, resolveTeamAName(match), resolveTeamBName(match), userId);
    }

    private MatchPollResponse buildMatchPollResponse(
            SportsMatchPoll poll,
            List<SportsMatchPollVote> votes,
            String teamAName,
            String teamBName,
            Long userId
    ) {
        String question = poll != null ? poll.getQuestion() : "Who takes the early momentum?";
        List<String> options = resolvePollOptions(poll, teamAName, teamBName);
        int totalVotes = votes.size();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String opt : options) {
            counts.put(opt, 0);
        }
        String myVote = null;
        for (SportsMatchPollVote v : votes) {
            if (Objects.equals(v.getUserId(), userId)) {
                myVote = v.getSelectedOption();
            }
            for (String opt : options) {
                if (opt.equalsIgnoreCase(v.getSelectedOption())) {
                    counts.put(opt, counts.get(opt) + 1);
                    break;
                }
            }
        }
        List<MatchPollOptionResult> optionResults = options.stream().map(opt -> {
            int c = counts.getOrDefault(opt, 0);
            int pct = totalVotes == 0 ? 0 : Math.round((c * 100f) / totalVotes);
            return new MatchPollOptionResult(opt, c, pct);
        }).toList();

        return new MatchPollResponse(question, optionResults, totalVotes, myVote, poll != null);
    }

    private List<String> resolvePollOptions(SportsMatchPoll poll, String teamAName, String teamBName) {
        if (poll != null && poll.getOptionsJson() != null && !poll.getOptionsJson().isBlank()) {
            try {
                List<String> parsed = objectMapper.readValue(poll.getOptionsJson(), new TypeReference<>() {});
                if (parsed != null && parsed.size() >= 2) {
                    return parsed;
                }
            } catch (Exception ignored) {
                // fallback to default options
            }
        }
        return List.of(teamAName, teamBName, "Too close to call");
    }

    @Transactional
    public void resolvePicksForMatch(Long matchId) {
        SportsTournamentMatch match = matchRepo.findById(matchId).orElse(null);
        if (match == null) return;

        boolean isCompleted = COMPLETED_STATUSES.contains(match.getStatus());
        boolean isVoid = VOID_STATUSES.contains(match.getStatus());
        if (!isCompleted && !isVoid) return;

        List<SportsFanPick> picks = pickRepo.findByMatchId(matchId);
        if (picks.isEmpty()) return;

        String winningSide = isCompleted ? resolveWinningSide(match) : null;
        if (isCompleted && winningSide == null) {
            return;
        }
        String momPlayerName = isCompleted ? findMomPlayerName(matchId) : null;

        LocalDateTime now = LocalDateTime.now();
        Set<Long> affectedUsers = new HashSet<>();
        Long communityId = null;

        for (SportsFanPick pick : picks) {
            if (!"PENDING".equals(pick.getStatus())) continue;
            communityId = pick.getCommunityId();
            affectedUsers.add(pick.getUserId());

            if (isVoid) {
                pick.setStatus("VOID");
                pick.setPointsAwarded(0);
                pick.setResolvedAt(now);
            } else if (winningSide.equals(pick.getPickedSide())) {
                pick.setStatus("WON");
                int pts = BASE_WIN_POINTS;
                if (pick.getPlayerPick() != null && momPlayerName != null
                        && pick.getPlayerPick().equalsIgnoreCase(momPlayerName.trim())) {
                    pts += PLAYER_PICK_BONUS;
                }
                if (isScoreCallAccurate(pick.getScoreCall(), match, winningSide)) {
                    pts += SCORE_CALL_BONUS;
                }
                pts = pts * (pick.isPowerPick() ? POWER_PICK_MULTIPLIER : 1);
                pick.setPointsAwarded(pts);
                pick.setResolvedAt(now);
            } else {
                pick.setStatus("LOST");
                pick.setPointsAwarded(0);
                pick.setResolvedAt(now);
            }
            pickRepo.save(pick);
        }

        if (communityId != null) {
            for (Long uid : affectedUsers) {
                recomputeUserStatsAndBadges(communityId, uid);
            }
        }
    }

    @Transactional
    public List<FanLeaderboardEntryResponse> getLeaderboard(Long communityId, Long currentUserId) {
        reconcilePendingPicksForCommunity(communityId);

        List<SportsFanStats> rows = statsRepo
                .findByCommunityIdOrderByTotalPointsDescCorrectPicksDescBestStreakDesc(communityId);
        if (rows.isEmpty()) {
            return List.of();
        }

        List<Long> userIds = rows.stream().map(SportsFanStats::getUserId).toList();
        Map<Long, AppUser> usersById = userRepo.findAllById(userIds).stream()
                .collect(Collectors.toMap(AppUser::getId, u -> u));

        Map<Long, List<SportsFanBadge>> badgesByUser = badgeRepo.findByCommunityId(communityId).stream()
                .collect(Collectors.groupingBy(SportsFanBadge::getUserId));

        List<FanLeaderboardEntryResponse> result = new ArrayList<>();
        int rank = 1;
        for (SportsFanStats s : rows) {
            AppUser u = usersById.get(s.getUserId());
            String name = u != null && u.getFullName() != null ? u.getFullName() : "Resident #" + s.getUserId();
            String flat = u != null ? u.getFlatNo() : null;
            double accuracy = s.getTotalPicks() > 0
                    ? Math.round((s.getCorrectPicks() * 1000.0) / s.getTotalPicks()) / 10.0
                    : 0.0;

            List<FanBadgeResponse> earnedBadges = badgesByUser
                    .getOrDefault(s.getUserId(), List.of())
                    .stream()
                    .map(b -> new FanBadgeResponse(
                            b.getBadgeCode(), b.getBadgeName(), b.getBadgeDescription(),
                            b.getBadgeIcon(), b.getRarity(), true, b.getEarnedAt()))
                    .toList();

            result.add(new FanLeaderboardEntryResponse(
                    rank++,
                    s.getUserId(),
                    name,
                    flat,
                    s.getTotalPoints(),
                    s.getTotalPicks(),
                    s.getCorrectPicks(),
                    accuracy,
                    s.getCurrentStreak(),
                    s.getBestStreak(),
                    s.getPowerPicksWon(),
                    earnedBadges,
                    Objects.equals(s.getUserId(), currentUserId)
            ));
        }
        return result;
    }

    @Transactional
    public FanProfileResponse getMyFanProfile(Long communityId, Long userId) {
        reconcilePendingPicksForCommunity(communityId);

        SportsFanStats stats = statsRepo.findByCommunityIdAndUserId(communityId, userId)
                .orElse(SportsFanStats.builder().communityId(communityId).userId(userId).build());

        List<SportsFanStats> allStats = statsRepo
                .findByCommunityIdOrderByTotalPointsDescCorrectPicksDescBestStreakDesc(communityId);
        int rank = 0;
        for (int i = 0; i < allStats.size(); i++) {
            if (Objects.equals(allStats.get(i).getUserId(), userId)) {
                rank = i + 1;
                break;
            }
        }

        Map<String, SportsFanBadge> earnedMap = badgeRepo
                .findByCommunityIdAndUserIdOrderByEarnedAtDesc(communityId, userId)
                .stream()
                .collect(Collectors.toMap(SportsFanBadge::getBadgeCode, b -> b, (a, b) -> a));

        List<FanBadgeResponse> badgeCatalog = BADGE_CATALOG.stream()
                .map(def -> {
                    SportsFanBadge earned = earnedMap.get(def.code());
                    return new FanBadgeResponse(
                            def.code(), def.name(), def.description(), def.icon(), def.rarity(),
                            earned != null, earned != null ? earned.getEarnedAt() : null);
                })
                .toList();

        List<SportsFanPick> userPicks = pickRepo
                .findByCommunityIdAndUserIdOrderByCreatedAtDesc(communityId, userId);
        Map<Long, SportsTournamentMatch> matchMap = userPicks.isEmpty()
                ? Map.of()
                : matchRepo.findAllById(userPicks.stream().map(SportsFanPick::getMatchId).distinct().toList())
                        .stream()
                        .collect(Collectors.toMap(SportsTournamentMatch::getId, m -> m));

        List<FanPickResponse> recentPicks = userPicks.stream()
                .limit(20)
                .map(p -> toPickResponse(p, matchMap.get(p.getMatchId())))
                .toList();

        int usedThisWeek = (int) countPowerPicksLast7Days(communityId, userId);
        int remainingThisWeek = Math.max(0, WEEKLY_POWER_PICK_LIMIT - usedThisWeek);
        double accuracy = stats.getTotalPicks() > 0
                ? Math.round((stats.getCorrectPicks() * 1000.0) / stats.getTotalPicks()) / 10.0
                : 0.0;

        return new FanProfileResponse(
                rank,
                allStats.size(),
                stats.getTotalPoints(),
                stats.getTotalPicks(),
                stats.getCorrectPicks(),
                accuracy,
                stats.getCurrentStreak(),
                stats.getBestStreak(),
                usedThisWeek,
                remainingThisWeek,
                stats.getPowerPicksWon(),
                badgeCatalog,
                recentPicks
        );
    }

    private void reconcilePendingPicksForCommunity(Long communityId) {
        List<SportsFanPick> pending = pickRepo.findByCommunityIdAndStatus(communityId, "PENDING");
        if (pending.isEmpty()) return;

        Set<Long> matchIds = pending.stream().map(SportsFanPick::getMatchId).collect(Collectors.toSet());
        List<SportsTournamentMatch> matches = matchRepo.findAllById(matchIds);
        for (SportsTournamentMatch m : matches) {
            if (COMPLETED_STATUSES.contains(m.getStatus()) || VOID_STATUSES.contains(m.getStatus())) {
                resolvePicksForMatch(m.getId());
            }
        }
    }

    private void recomputeUserStatsAndBadges(Long communityId, Long userId) {
        List<SportsFanPick> allPicks = pickRepo
                .findByCommunityIdAndUserIdOrderByCreatedAtDesc(communityId, userId);
        List<SportsFanPick> resolved = pickRepo
                .findByCommunityIdAndUserIdAndStatusNotOrderByResolvedAtAsc(communityId, userId, "PENDING");

        int correct = 0;
        int powerWon = 0;
        int totalPoints = 0;
        int currentStreak = 0;
        int bestStreak = 0;

        for (SportsFanPick p : resolved) {
            if ("WON".equals(p.getStatus())) {
                correct++;
                currentStreak++;
                if (currentStreak > bestStreak) {
                    bestStreak = currentStreak;
                }
                if (p.isPowerPick()) {
                    powerWon++;
                }
                int streakBonus = currentStreak >= 3 ? STREAK_BONUS_POINTS : 0;
                int expectedPts = (BASE_WIN_POINTS * (p.isPowerPick() ? POWER_PICK_MULTIPLIER : 1)) + streakBonus;
                if (p.getPointsAwarded() != expectedPts) {
                    p.setPointsAwarded(expectedPts);
                    pickRepo.save(p);
                }
                totalPoints += expectedPts;
            } else if ("LOST".equals(p.getStatus())) {
                currentStreak = 0;
            }
        }

        SportsFanStats stats = getOrCreateStats(communityId, userId);
        stats.setTotalPicks(allPicks.size());
        stats.setCorrectPicks(correct);
        stats.setPowerPicksUsed((int) allPicks.stream().filter(SportsFanPick::isPowerPick).count());
        stats.setPowerPicksWon(powerWon);
        stats.setTotalPoints(totalPoints);
        stats.setCurrentStreak(currentStreak);
        stats.setBestStreak(bestStreak);
        statsRepo.save(stats);

        if (!allPicks.isEmpty()) awardBadgeIfMissing(communityId, userId, "FIRST_PICK");
        if (correct >= 1) awardBadgeIfMissing(communityId, userId, "FIRST_WIN");
        if (bestStreak >= 3) awardBadgeIfMissing(communityId, userId, "HOT_STREAK_3");
        if (bestStreak >= 5) awardBadgeIfMissing(communityId, userId, "STREAK_5");
        if (powerWon >= 1) awardBadgeIfMissing(communityId, userId, "POWER_PLAYER");
        if (correct >= 10) awardBadgeIfMissing(communityId, userId, "ORACLE_10");
        if (totalPoints >= 100) awardBadgeIfMissing(communityId, userId, "CENTURION_100");
    }

    private void awardBadgeIfMissing(Long communityId, Long userId, String code) {
        if (badgeRepo.existsByCommunityIdAndUserIdAndBadgeCode(communityId, userId, code)) {
            return;
        }
        BadgeDef def = BADGE_CATALOG.stream().filter(b -> b.code().equals(code)).findFirst().orElse(null);
        if (def == null) return;

        badgeRepo.save(SportsFanBadge.builder()
                .communityId(communityId)
                .userId(userId)
                .badgeCode(def.code())
                .badgeName(def.name())
                .badgeDescription(def.description())
                .badgeIcon(def.icon())
                .rarity(def.rarity())
                .earnedAt(LocalDateTime.now())
                .build());
    }

    private SportsFanStats getOrCreateStats(Long communityId, Long userId) {
        return statsRepo.findByCommunityIdAndUserId(communityId, userId)
                .orElseGet(() -> statsRepo.save(SportsFanStats.builder()
                        .communityId(communityId)
                        .userId(userId)
                        .build()));
    }

    private long countPowerPicksLast7Days(Long communityId, Long userId) {
        return pickRepo.countByCommunityIdAndUserIdAndPowerPickTrueAndCreatedAtAfter(
                communityId, userId, LocalDateTime.now().minusDays(7));
    }

    private boolean isMatchPickable(SportsTournamentMatch m) {
        if (m == null || !OPEN_FOR_PICKS.contains(m.getStatus())) return false;
        if (m.getTeamA() == null && (m.getPlaceholderTeamA() == null || m.getPlaceholderTeamA().isBlank())) return false;
        if (m.getTeamB() == null && (m.getPlaceholderTeamB() == null || m.getPlaceholderTeamB().isBlank())) return false;
        return m.getScheduledAt() == null || m.getScheduledAt().isAfter(LocalDateTime.now());
    }

    private String resolveTeamAName(SportsTournamentMatch m) {
        if (m.getTeamA() != null && m.getTeamA().getTeamName() != null) return m.getTeamA().getTeamName();
        if (m.getPlaceholderTeamA() != null && !m.getPlaceholderTeamA().isBlank()) return m.getPlaceholderTeamA();
        return "Team A";
    }

    private String resolveTeamBName(SportsTournamentMatch m) {
        if (m.getTeamB() != null && m.getTeamB().getTeamName() != null) return m.getTeamB().getTeamName();
        if (m.getPlaceholderTeamB() != null && !m.getPlaceholderTeamB().isBlank()) return m.getPlaceholderTeamB();
        return "Team B";
    }

    private String resolveWinningSide(SportsTournamentMatch m) {
        if (m.getWinnerSide() != null) {
            String ws = m.getWinnerSide().trim().toUpperCase(Locale.ROOT);
            if ("TEAM_A".equals(ws) || "A".equals(ws)) return "TEAM_A";
            if ("TEAM_B".equals(ws) || "B".equals(ws)) return "TEAM_B";
        }
        if (m.getWinner() != null) {
            if (m.getTeamA() != null && Objects.equals(m.getWinner().getId(), m.getTeamA().getId())) return "TEAM_A";
            if (m.getTeamB() != null && Objects.equals(m.getWinner().getId(), m.getTeamB().getId())) return "TEAM_B";
        }
        if (m.getWinnerName() != null && !m.getWinnerName().isBlank()) {
            if (m.getWinnerName().equalsIgnoreCase(resolveTeamAName(m))) return "TEAM_A";
            if (m.getWinnerName().equalsIgnoreCase(resolveTeamBName(m))) return "TEAM_B";
        }
        return null;
    }

    private String findMomPlayerName(Long matchId) {
        if (em == null) return null;
        try {
            @SuppressWarnings("unchecked")
            List<Object> rows = em.createNativeQuery("SELECT mom_player_name FROM cricket_scorecard WHERE match_id = :id LIMIT 1")
                    .setParameter("id", matchId)
                    .getResultList();
            return rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String trimToNull(String val, int maxLen) {
        if (val == null) return null;
        String trimmed = val.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    private static boolean isScoreCallAccurate(String scoreCall, SportsTournamentMatch match, String winningSide) {
        if (scoreCall == null || scoreCall.isBlank()) return false;
        String rawScore = "TEAM_A".equals(winningSide) ? match.getScoreTeamA() : match.getScoreTeamB();
        if (rawScore == null || rawScore.isBlank()) return false;
        try {
            int actualRuns = Integer.parseInt(rawScore.replaceAll("[^0-9].*$", ""));
            int calledRuns = Integer.parseInt(scoreCall.replaceAll("[^0-9].*$", ""));
            return Math.abs(actualRuns - calledRuns) <= 15;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private FanPickResponse toPickResponse(SportsFanPick p, SportsTournamentMatch m) {
        String matchTitle = m != null ? resolveTeamAName(m) + " vs " + resolveTeamBName(m) : "Match #" + p.getMatchId();
        String tournamentName = (m != null && m.getConfig() != null) ? m.getConfig().getTournamentName() : "Tournament";
        return new FanPickResponse(
                p.getId(),
                p.getMatchId(),
                matchTitle,
                tournamentName,
                p.getPickedSide(),
                p.getPickedTeamId(),
                p.getPickedTeamName(),
                p.isPowerPick(),
                p.getPlayerPick(),
                p.getScoreCall(),
                p.getPollAnswer(),
                p.getStatus(),
                p.getPointsAwarded(),
                p.getCreatedAt(),
                p.getResolvedAt()
        );
    }
}
