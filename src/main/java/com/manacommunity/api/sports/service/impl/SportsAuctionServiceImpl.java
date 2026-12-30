package com.manacommunity.api.sports.service.impl;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.PlayerWithBidResponse;
import com.manacommunity.api.sports.dto.AssignPlayerRequest;
import com.manacommunity.api.sports.dto.EditLastBidRequest;
import com.manacommunity.api.sports.dto.SoldPlayerRequest;
import com.manacommunity.api.sports.dto.UpdateSoldPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionBidResponse;
import com.manacommunity.api.sports.dto.SportsAuctionConfigRequest;
import com.manacommunity.api.sports.dto.SportsAuctionConfigResponse;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerResponse;
import com.manacommunity.api.sports.dto.SportsAuctionStatsResponse;
import com.manacommunity.api.sports.dto.SportsAuctionTeamPlayerResponse;
import com.manacommunity.api.sports.dto.SportsAuctionTeamResponse;
import com.manacommunity.api.sports.dto.SportsAuctionUndoResponse;
import com.manacommunity.api.sports.model.SportsAuctionBid;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionConfigCategory;
import com.manacommunity.api.sports.model.SportsAuctionDisputeCommittee;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionSessionLog;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.repository.SportsAuctionBidRepository;
import com.manacommunity.api.sports.repository.SportsAuctionConfigCategoryRepository;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsAuctionDisputeCommitteeRepository;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsAuctionSessionLogRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;


import com.manacommunity.api.security.AuditAction;

import com.manacommunity.api.security.AuditModule;

import com.manacommunity.api.security.AuditService;

import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.model.AppUser;

import com.manacommunity.api.dto.*;
import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.sports.dto.AssignPlayerRequest;
import com.manacommunity.api.sports.util.AuctionCaptains;
import com.manacommunity.api.sports.service.SportsAuctionService;
import com.manacommunity.api.sports.util.SquadLimitRule;
import com.manacommunity.api.sports.service.SportsAuctionWebSocketService;
import com.manacommunity.api.service.NotificationManagementService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsAuctionServiceImpl implements SportsAuctionService {

    private final SportsAuctionConfigRepository configRepo;
    private final SportsAuctionPlayerRepository playerRepo;
    private final SportsAuctionBidRepository bidRepo;
    private final SportsAuctionTeamRepository teamRepo;
    private final SportsAuctionSessionLogRepository logRepo;
    private final SportsMetaRepository sportRepo;
    private final AppUserRepository userRepo;
    private final SportsAuctionConfigCategoryRepository auctionConfigCategoryRepo;
    private final SportsAuctionDisputeCommitteeRepository committeeRepo;
    private final com.manacommunity.api.sports.repository.SportsEventRegistrationRepository registrationRepo;
    private final com.manacommunity.api.sports.repository.SportsEventRepository eventRepo;
    private final com.manacommunity.api.security.AuditService auditService;
    private final MeterRegistry meterRegistry;
    private final NotificationManagementService notificationService;
    private final SportsAuctionWebSocketService auctionWs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsAuctionCacheService auctionCacheService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.ratelimit.AuctionBidRateLimiter bidRateLimiter;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsMessagePublisher sqsMessagePublisher;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsProperties sqsProperties;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.sqs.AuctionNotificationSqsHandler auctionNotificationSqsHandler;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsAnalyticsCacheService analyticsCacheService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsDashboardCacheService dashboardCacheService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.security.CommunityMembershipService membershipService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.user.repository.FamilyMemberRepository familyMemberRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.ChatService chatService;

    private String resolveProfilePicUrl(SportsAuctionPlayer player) {
        if (player == null) return null;
        AppUser user;
        try {
            user = player.getUser();
        } catch (org.hibernate.LazyInitializationException e) {
            return null;
        }
        if (user == null) return null;

        String directUrl = com.manacommunity.api.sports.util.AuctionPlayerPhoto.urlFor(user, player.getPlayerName());
        if (directUrl != null) {
            return directUrl;
        }
        if (familyMemberRepository == null) {
            return null;
        }
        try {
            Long userId = user.getId();
            if (userId == null) return null;
            List<com.manacommunity.api.user.model.FamilyMember> members =
                    familyMemberRepository.findByUserIdOrderByCreatedAtAsc(userId);
            return com.manacommunity.api.sports.util.AuctionPlayerPhoto.urlFor(user, members, player.getPlayerName());
        } catch (org.hibernate.LazyInitializationException e) {
            return null;
        }
    }

    private Long resolveConfigCommunityId(SportsAuctionConfig config) {
        if (config == null) return null;
        if (config.getCommunity() != null) return config.getCommunity().getId();
        if (config.getEvent() != null && config.getEvent().getCommunity() != null) {
            return config.getEvent().getCommunity().getId();
        }
        if (config.getCreatedBy() != null && config.getCreatedBy().getCommunity() != null) {
            return config.getCreatedBy().getCommunity().getId();
        }
        return null;
    }

    private void assertUserAuthorizedForCommunity(Long communityId, AppUser user) {
        if (user == null) {
            throw new org.springframework.security.access.AccessDeniedException("Authenticated user required");
        }
        if (user.hasRole(com.manacommunity.api.constants.PermissionConstants.ROLE_SUPER_ADMIN)) {
            return;
        }
        // A record that cannot be tied to a society belongs to nobody but the platform administrator.
        boolean authorized = communityId != null && (membershipService != null
                ? membershipService.isUserAuthorizedForCommunity(user.getId(), communityId)
                : (user.getCommunity() != null && communityId.equals(user.getCommunity().getId())));
        if (!authorized) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Access denied: auction resource belongs to another community");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void requireCaptainCandidate(Long configId, Long userId) {
        if (userId == null) return;
        requireConfigAccess(configId, userRepo.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId)));
    }

    @Override
    @Transactional(readOnly = true)
    public void requireConfigAccess(Long configId, AppUser user) {
        if (configId == null) return;
        SportsAuctionConfig config = configRepo.findById(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        assertUserAuthorizedForCommunity(resolveConfigCommunityId(config), user);
    }

    @Override
    @Transactional(readOnly = true)
    public void requirePlayerAccess(Long playerId, AppUser user) {
        if (playerId == null) return;
        SportsAuctionPlayer player = playerRepo.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        Long commId = player.getCommunity() != null
                ? player.getCommunity().getId()
                : resolveConfigCommunityId(player.getConfig());
        assertUserAuthorizedForCommunity(commId, user);
    }

    @Override
    @Transactional(readOnly = true)
    public void requireTeamAccess(Long teamId, AppUser user) {
        if (teamId == null) return;
        SportsAuctionTeam team = teamRepo.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", teamId));
        Long commId = team.getCommunity() != null
                ? team.getCommunity().getId()
                : resolveConfigCommunityId(team.getConfig());
        assertUserAuthorizedForCommunity(commId, user);
    }

    @Override
    @Transactional(readOnly = true)
    public void requireEventAccess(Long eventId, AppUser user) {
        if (eventId == null) return;
        SportsEvent event = eventRepo.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEvent", eventId));
        Long commId = event.getCommunity() != null ? event.getCommunity().getId() : null;
        assertUserAuthorizedForCommunity(commId, user);
    }

    @Override
    public List<SportsAuctionConfig> getConfigsBySportAndCommunity(Long sportId, Long communityId) {
        if (communityId == null) {
            return configRepo.findBySportIdOrderByCreatedAtDesc(sportId);
        }
        return configRepo.findBySportIdAndCreatedByCommunityIdOrderByCreatedAtDesc(sportId, communityId);
    }
    @Override
    public List<SportsAuctionConfig> getAllConfigsByCommunity(Long communityId) {
        if (communityId == null) return List.of();
        return configRepo.findByCreatedByCommunityIdOrderByCreatedAtDesc(communityId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionConfig> getAllConfigs() {
        return configRepo.findAllByOrderByCreatedAtDesc();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionConfigResponse> getAllConfigResponses() {
        return configRepo.findAllWithAssociations().stream()
                .map(this::toConfigResponse).toList();
    }
    @Override
    @Transactional(readOnly = true)
    public SportsAuctionConfigResponse getConfigResponse(Long id) {
        SportsAuctionConfig config = configRepo.findById(id).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", id));
        return toConfigResponse(config);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionConfigResponse> getConfigResponsesBySportAndCommunity(Long sportId, Long communityId) {
        List<SportsAuctionConfig> configs = communityId == null
                ? configRepo.findBySportIdWithAssociations(sportId)
                : configRepo.findBySportIdAndCommunityIdWithAssociations(sportId, communityId);
        return configs.stream().map(this::toConfigResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionConfigResponse> getConfigResponsesByCommunity(Long communityId) {
        if (communityId == null) return List.of();
        return configRepo.findByCommunityIdWithAssociations(communityId).stream()
                .map(this::toConfigResponse).toList();
    }

    private SportsAuctionConfigResponse toConfigResponse(SportsAuctionConfig config) {
        List<String> categories = auctionConfigCategoryRepo.findByConfigId(config.getId())
                .stream()
                .map(SportsAuctionConfigCategory::getCategoryName)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (categories.isEmpty() && config.getPlayers() != null) {
            categories = config.getPlayers().stream()
                    .map(SportsAuctionPlayer::getCategory)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .collect(Collectors.toList());
        }

        List<String> committee = committeeRepo.findByConfigId(config.getId())
                .stream()
                .map(SportsAuctionDisputeCommittee::getMemberName)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
        if (committee.isEmpty() && config.getCommitteeMembers() != null) {
            committee = config.getCommitteeMembers().stream()
                    .map(SportsAuctionDisputeCommittee::getMemberName)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toList());
        }

        int effectiveTotalTeams = resolveEffectiveTotalTeams(config, teamRepo.findByConfigIdOrderByTeamName(config.getId()));
        int effectiveTotalPlayers = resolveEffectiveTotalPlayers(config);
        int maxSquadSize = (int) SquadLimitRule.maxSquadSize(effectiveTotalTeams, effectiveTotalPlayers);

        return new SportsAuctionConfigResponse(
                config.getId(),
                config.getEvent() != null ? config.getEvent().getId() : null,
                config.getEvent() != null ? config.getEvent().getName() : null,
                config.getSport() != null ? config.getSport().getName() : null,
                config.getSport() != null ? config.getSport().getId() : null,
                config.getCommunity() != null ? config.getCommunity().getId() : null,
                config.getSeasonName(),
                config.getAuctionFormat() != null ? config.getAuctionFormat().name() : null,
                effectiveTotalTeams,
                effectiveTotalPlayers,
                config.getBudgetPerTeam() != null ? config.getBudgetPerTeam() : 0L,
                config.getBasePrice() != null ? config.getBasePrice() : 0,
                config.getBidIncrementDefault() != null ? config.getBidIncrementDefault() : 0,
                config.getBidIncrementThreshold() != null ? config.getBidIncrementThreshold() : 0L,
                config.getBidIncrementAbove() != null ? config.getBidIncrementAbove() : 0,
                config.getBidTimerSeconds() != null ? config.getBidTimerSeconds() : 30,
                Boolean.TRUE.equals(config.getRtmEnabled()),
                config.getUnsoldRule() != null ? config.getUnsoldRule().name() : null,
                config.getStatus() != null ? config.getStatus().name() : null,
                categories,
                committee,
                config.getSquadLimit() != null ? config.getSquadLimit() : 0,
                maxSquadSize
        );
    }

    private int resolveEffectiveTotalTeams(SportsAuctionConfig config, List<SportsAuctionTeam> teams) {
        int configured = config.getTotalTeams() != null ? config.getTotalTeams() : 0;
        if (configured > 0) {
            return configured;
        }
        long playing = teams == null ? 0L : teams.stream().filter(AuctionCaptains::takesPartInAuction).count();
        return playing > 0 ? (int) playing : (teams == null ? 0 : teams.size());
    }

    private int resolveEffectiveTotalPlayers(SportsAuctionConfig config) {
        int configured = config.getTotalPlayers() != null ? config.getTotalPlayers() : 0;
        List<SportsAuctionPlayer> pool = playerRepo.findByConfigId(config.getId());
        if (pool == null || pool.isEmpty()) {
            return configured;
        }
        List<SportsAuctionTeam> teams = teamRepo.findByConfigIdOrderByTeamName(config.getId());
        Set<String> captainRegKeys = captainRegistrationKeysFor(config);
        long activeCount = pool.stream()
                .filter(p -> p.getStatus() != SportsAuctionPlayer.PlayerStatus.WITHDRAWN)
                .filter(p -> !AuctionCaptains.isCaptainEntry(p, teams, captainRegKeys))
                .count();
        return Math.max(configured, (int) activeCount);
    }

    private int resolveMinBasePrice(SportsAuctionConfig config, SportsAuctionPlayer currentPlayer) {
        int cfgBase = config.getBasePrice() != null && config.getBasePrice() > 0 ? config.getBasePrice() : 0;
        int playerBase = currentPlayer != null && currentPlayer.getBasePrice() != null && currentPlayer.getBasePrice() > 0
                ? currentPlayer.getBasePrice() : cfgBase;
        List<SportsAuctionPlayer> pool = playerRepo.findByConfigId(config.getId());
        if (pool == null || pool.isEmpty()) {
            return playerBase > 0 ? playerBase : cfgBase;
        }
        int minPoolBase = pool.stream()
                .filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.QUEUED
                        || p.getStatus() == SportsAuctionPlayer.PlayerStatus.SELLING)
                .map(p -> p.getBasePrice() != null && p.getBasePrice() > 0 ? p.getBasePrice() : cfgBase)
                .filter(b -> b > 0)
                .min(Integer::compareTo)
                .orElse(0);
        if (minPoolBase > 0) {
            return cfgBase > 0 ? Math.min(cfgBase, minPoolBase) : minPoolBase;
        }
        return playerBase > 0 ? playerBase : cfgBase;
    }

    /** The limit has to fit inside a squad: the biggest a team can be is totalPlayers / totalTeams, rounded up. */
    private static void validateSquadLimit(Integer limit, Integer totalTeams, Integer totalPlayers) {
        if (!SquadLimitRule.isActive(limit) || totalTeams == null || totalTeams <= 0
                || totalPlayers == null || totalPlayers <= 0) {
            return;
        }
        long maxSquad = (long) Math.ceil((double) totalPlayers / totalTeams);
        if (limit > maxSquad) {
            throw new AuctionStateException("Squad limit " + limit + " is more than a team can hold (" + maxSquad
                    + " players for " + totalTeams + " teams and " + totalPlayers + " players).");
        }
    }

    /**
     * With a squad limit, a team that has reached it must wait until every other team that can still
     * buy a player has also reached it, before buying extra players.
     */
    private void assertSquadLimitAllows(SportsAuctionConfig config, SportsAuctionTeam team, int minRemainingBasePrice) {
        Integer limit = config.getSquadLimit();
        if (!SquadLimitRule.isActive(limit)) {
            return;
        }
        List<SportsAuctionPlayer.PlayerStatus> owned =
                List.of(SportsAuctionPlayer.PlayerStatus.SOLD, SportsAuctionPlayer.PlayerStatus.RETAINED);
        long teamCount = playerRepo.countByAssignedTeamIdAndStatusIn(team.getId(), owned);
        if (teamCount < limit) {
            return;
        }
        List<SportsAuctionTeam> allTeams = teamRepo.findByConfigIdOrderByTeamName(config.getId());
        long maxSquadSize = SquadLimitRule.maxSquadSize(
                resolveEffectiveTotalTeams(config, allTeams),
                resolveEffectiveTotalPlayers(config));
        // Only the teams on the auction screens that can still afford/add players count; an unconfirmed
        // team or a team already out of budget (< minRemainingBasePrice) must not deadlock the auction.
        java.util.LinkedHashMap<String, Long> others = new java.util.LinkedHashMap<>();
        for (SportsAuctionTeam other : allTeams) {
            if (other.getId().equals(team.getId()) || !AuctionCaptains.takesPartInAuction(other)) continue;
            long otherCount = playerRepo.countByAssignedTeamIdAndStatusIn(other.getId(), owned);
            if (maxSquadSize > 0 && otherCount >= maxSquadSize) continue;
            long otherRem = other.getRemainingBudget() != null ? other.getRemainingBudget() : 0L;
            if (minRemainingBasePrice > 0 && otherRem < minRemainingBasePrice) continue;
            others.put(other.getTeamName() != null ? other.getTeamName() : "Team " + other.getId(), otherCount);
        }
        if (SquadLimitRule.mustWait(limit, teamCount, others.values())) {
            List<String> below = others.entrySet().stream()
                    .filter(e -> e.getValue() < limit)
                    .map(e -> e.getKey() + " (" + e.getValue() + ")")
                    .toList();
            throw new AuctionStateException(SquadLimitRule.message(limit, below));
        }
    }

    /**
     * Validates squad capacity, squad-limit round, available budget, and mandatory purse reserve
     * before acquiring or bidding on a player.
     */
    private void assertCanAcquirePlayer(
            SportsAuctionConfig config,
            SportsAuctionPlayer player,
            SportsAuctionTeam team,
            long amount,
            long effectiveAvailable,
            boolean checkSquadRules,
            boolean checkMaxBidReserve) {
        List<SportsAuctionTeam> allTeams = teamRepo.findByConfigIdOrderByTeamName(config.getId());
        int effectiveTeams = resolveEffectiveTotalTeams(config, allTeams);
        int effectivePlayers = resolveEffectiveTotalPlayers(config);
        long maxSquadSize = SquadLimitRule.maxSquadSize(effectiveTeams, effectivePlayers);
        List<SportsAuctionPlayer.PlayerStatus> owned =
                List.of(SportsAuctionPlayer.PlayerStatus.SOLD, SportsAuctionPlayer.PlayerStatus.RETAINED);
        long acquiredPlayers = playerRepo.countByAssignedTeamIdAndStatusIn(team.getId(), owned);

        if (checkSquadRules) {
            if (maxSquadSize > 0 && acquiredPlayers >= maxSquadSize) {
                throw new AuctionStateException("Team squad is full (maximum " + maxSquadSize + " players)");
            }
            int minBase = resolveMinBasePrice(config, player);
            assertSquadLimitAllows(config, team, minBase);
        }

        if (effectiveAvailable < amount) {
            throw new AuctionStateException("Team budget insufficient. Available: ₹" + effectiveAvailable);
        }

        if (checkMaxBidReserve && SquadLimitRule.isActive(config.getSquadLimit())) {
            int reserveBase = config.getBasePrice() != null && config.getBasePrice() > 0
                    ? config.getBasePrice() : resolveMinBasePrice(config, player);
            long reserve = SquadLimitRule.mandatoryReserveForRemainingSlots(
                    config.getSquadLimit(), acquiredPlayers, reserveBase);
            long maxBidAllowed = Math.max(0L, effectiveAvailable - reserve);
            if (amount > maxBidAllowed) {
                long remainingAfterThis = Math.max(0L, config.getSquadLimit() - acquiredPlayers - 1);
                throw new AuctionStateException("Team must keep ₹" + reserve + " in reserve for "
                        + remainingAfterThis + " remaining required player(s) (minimum ₹" + reserveBase
                        + " each). Maximum bid allowed: ₹" + maxBidAllowed);
            }
        }
    }

    // ── CREATE AUCTION CONFIG ─────────────────────────────────────
    @Override
    @Transactional
    public SportsAuctionConfig createConfig(SportsAuctionConfigRequest req, Long adminUserId) {
        if (configRepo.existsBySportIdAndSeasonName(req.sportId(), req.seasonName()))
            throw new AuctionStateException("Auction already exists for this sport and season");

        validateSquadLimit(req.squadLimit(), req.totalTeams(), req.totalPlayers());

        AppUser adminUser = userRepo.findById(adminUserId).orElse(null);
        SportsEvent sportsEvent = req.eventId() != null ? eventRepo.findById(req.eventId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsEvent", req.eventId())) : null;
        com.manacommunity.api.model.Community targetCommunity = sportsEvent != null && sportsEvent.getCommunity() != null
                ? sportsEvent.getCommunity()
                : (adminUser != null ? adminUser.getCommunity() : null);

        SportsAuctionConfig config = SportsAuctionConfig.builder()
            .sport(sportRepo.findById(req.sportId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("Sport", req.sportId())))
            .event(sportsEvent)
            .community(targetCommunity)
            .seasonName(req.seasonName())
            .auctionFormat(SportsAuctionConfig.AuctionFormat.valueOf(req.auctionFormat()))
            .totalTeams(req.totalTeams())
            .totalPlayers(req.totalPlayers())
            .budgetPerTeam(req.budgetPerTeam())
            .basePrice(req.basePrice())
            .bidIncrementDefault(req.bidIncrementDefault())
            .bidIncrementThreshold(req.bidIncrementThreshold())
            .bidIncrementAbove(req.bidIncrementAbove())
            .bidTimerSeconds(req.bidTimerSeconds())
            .squadLimit(SquadLimitRule.isActive(req.squadLimit()) ? req.squadLimit() : null)
            .rtmEnabled(Boolean.TRUE.equals(req.rtmEnabled()))
            .unsoldRule(SportsAuctionConfig.UnsoldRule.valueOf(
                req.unsoldRule() != null ? req.unsoldRule() : "ROTATION_AUCTION"))
            .status(SportsAuctionConfig.AuctionStatus.DRAFT)
            .createdBy(adminUser != null ? adminUser : userRepo.getReferenceById(adminUserId))
            .build();

        SportsAuctionConfig saved = configRepo.save(config);
        if (auctionCacheService != null) {
            auctionCacheService.invalidate(saved.getId());
        }

        // Persist categories
        if (req.categories() != null) {
            req.categories().forEach(cat ->
                auctionConfigCategoryRepo.save(new SportsAuctionConfigCategory(saved, cat)));
        }
        // Persist committee members
        if (req.committeeMembers() != null) {
            req.committeeMembers().forEach(name ->
                committeeRepo.save(SportsAuctionDisputeCommittee.builder()
                    .config(saved).memberName(name).role("COMMITTEE_MEMBER").build()));
        }
        syncMissingRegistrationsAndEnsureTotalPlayers(saved);
        log.info("Auction config created: sport={} season={}", req.sportId(), req.seasonName());

        auditService.record(
            com.manacommunity.api.security.AuditAction.AUCTION_CONFIG_CREATED,
            com.manacommunity.api.security.AuditModule.AUCTION,
            "SportsAuctionConfig",
            String.valueOf(saved.getId()),
            null,
            "sportId=" + req.sportId() + ", season=" + req.seasonName() + ", teams=" + req.totalTeams()
        );

        return saved;
    }

    // ── UPDATE CONFIG (dynamically update pricing/rules) ──────────
    @Override
    @Transactional
    public SportsAuctionConfig updateConfig(Long configId, SportsAuctionConfigRequest req) {
        SportsAuctionConfig config = configRepo.findById(configId)
            .orElseThrow(() -> new IllegalArgumentException("Auction config not found: " + configId));

        if (config.getStatus() == SportsAuctionConfig.AuctionStatus.LIVE)
            throw new AuctionStateException("Cannot update rules while auction is LIVE. Pause first.");
        if (config.getStatus() == SportsAuctionConfig.AuctionStatus.COMPLETED
                || config.getStatus() == SportsAuctionConfig.AuctionStatus.CANCELLED)
            throw new AuctionStateException("Cannot update rules after auction is " + config.getStatus() + ".");

        // Apply all dynamic rule changes
        if (req.sportId() != null && (config.getSport() == null || !req.sportId().equals(config.getSport().getId()))) {
            config.setSport(sportRepo.findById(req.sportId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("Sport", req.sportId())));
        }
        if (req.seasonName() != null && !req.seasonName().isBlank()) {
            config.setSeasonName(req.seasonName());
        }
        if (req.auctionFormat() != null && !req.auctionFormat().isBlank()) {
            config.setAuctionFormat(SportsAuctionConfig.AuctionFormat.valueOf(req.auctionFormat()));
        }
        if (req.eventId() != null) {
            SportsEvent sportsEvent = eventRepo.findById(req.eventId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsEvent", req.eventId()));
            config.setEvent(sportsEvent);
            if (sportsEvent.getCommunity() != null) {
                config.setCommunity(sportsEvent.getCommunity());
            }
        } else {
            config.setEvent(null);
        }
        config.setTotalTeams(req.totalTeams());
        config.setTotalPlayers(req.totalPlayers());
        config.setBudgetPerTeam(req.budgetPerTeam());
        config.setBasePrice(req.basePrice());
        config.setBidIncrementDefault(req.bidIncrementDefault());
        config.setBidIncrementThreshold(req.bidIncrementThreshold());
        config.setBidIncrementAbove(req.bidIncrementAbove());
        config.setBidTimerSeconds(req.bidTimerSeconds());
        if (req.squadLimit() != null) {
            config.setSquadLimit(SquadLimitRule.isActive(req.squadLimit()) ? req.squadLimit() : null);
        }
        validateSquadLimit(config.getSquadLimit(), config.getTotalTeams(), config.getTotalPlayers());
        config.setRtmEnabled(Boolean.TRUE.equals(req.rtmEnabled()));
        if (req.unsoldRule() != null)
            config.setUnsoldRule(SportsAuctionConfig.UnsoldRule.valueOf(req.unsoldRule()));

        SportsAuctionConfig saved = configRepo.save(config);
        if (auctionCacheService != null) {
            auctionCacheService.invalidate(saved.getId());
        }

        // Synchronize categories if provided
        if (req.categories() != null) {
            auctionConfigCategoryRepo.deleteByConfigId(saved.getId());
            req.categories().forEach(cat ->
                auctionConfigCategoryRepo.save(new SportsAuctionConfigCategory(saved, cat)));
        }

        // Synchronize committee members if provided
        if (req.committeeMembers() != null) {
            committeeRepo.deleteByConfigId(saved.getId());
            req.committeeMembers().forEach(name ->
                committeeRepo.save(SportsAuctionDisputeCommittee.builder()
                    .config(saved).memberName(name).role("COMMITTEE_MEMBER").build()));
        }

        syncMissingRegistrationsAndEnsureTotalPlayers(saved);

        auditService.record(
            com.manacommunity.api.security.AuditAction.AUCTION_CONFIG_UPDATED,
            com.manacommunity.api.security.AuditModule.AUCTION,
            "SportsAuctionConfig",
            String.valueOf(saved.getId()),
            null,
            "status=" + saved.getStatus() + ", teams=" + saved.getTotalTeams()
        );

        return saved;
    }

    @Override
    @Transactional
    public SportsAuctionConfig updateStatus(Long configId, String status) {
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ManaCommunityException(
                        "Please configure the auction configuration before starting the auction.",
                        org.springframework.http.HttpStatus.BAD_REQUEST, "CONFIG_NOT_FOUND"));

        SportsAuctionConfig.AuctionStatus newStatus;
        try {
            newStatus = SportsAuctionConfig.AuctionStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw new AuctionStateException("Invalid auction status: " + status
                    + ". Valid values: " + java.util.Arrays.toString(SportsAuctionConfig.AuctionStatus.values()));
        }

        SportsAuctionConfig.AuctionStatus oldStatus = config.getStatus();
        if (oldStatus == newStatus) return config;

        if (!oldStatus.canTransitionTo(newStatus)) {
            throw new AuctionStateException("Cannot transition auction from " + oldStatus + " to " + newStatus + ".");
        }

        if (newStatus == SportsAuctionConfig.AuctionStatus.LIVE || newStatus == SportsAuctionConfig.AuctionStatus.ACTIVE) {
            long teamCount = teamRepo.countByConfigId(configId);
            if (teamCount < 2) {
                throw new AuctionStateException("Cannot start auction: At least 2 teams must be configured.");
            }
            long playerCount = playerRepo.countByConfigId(configId);
            if (playerCount == 0 && config.getEvent() != null) {
                int added = addMissingConfirmedRegistrations(config);
                if (added > 0) {
                    playerCount = Math.max(playerRepo.countByConfigId(configId), added);
                    if (config.getTotalPlayers() == null || config.getTotalPlayers() < playerCount) {
                        config.setTotalPlayers((int) playerCount);
                    }
                }
            }
            if (playerCount == 0) {
                throw new AuctionStateException("Cannot start auction: Player pool is empty.");
            }
            withdrawCaptainPlayers(config);
        }

        config.setStatus(newStatus);
        SportsAuctionConfig savedConfig = configRepo.save(config);

        if (auctionCacheService != null) {
            auctionCacheService.invalidate(configId);
        }
        if (analyticsCacheService != null) {
            analyticsCacheService.invalidateAll();
        }
        if (dashboardCacheService != null) {
            dashboardCacheService.invalidateAll();
        }

        auctionWs.broadcastStatusChange(configId, oldStatus.name(), newStatus.name());

        // Audit the lifecycle transitions only (start / end / pause), not every save.
        if (oldStatus != newStatus) {
            if (newStatus == SportsAuctionConfig.AuctionStatus.LIVE && oldStatus != SportsAuctionConfig.AuctionStatus.LIVE) {
                auditService.record(
                    com.manacommunity.api.security.AuditAction.AUCTION_STARTED,
                    com.manacommunity.api.security.AuditModule.AUCTION,
                    "SportsAuctionConfig", String.valueOf(configId),
                    String.valueOf(oldStatus), String.valueOf(newStatus));
                notifyAuctionTeamOwners(savedConfig, NotificationType.AUCTION_STARTED,
                        "Auction Started — " + savedConfig.getSeasonName(),
                        "The auction is now live!", NotificationPriority.HIGH);
            } else if (newStatus == SportsAuctionConfig.AuctionStatus.ACTIVE && oldStatus == SportsAuctionConfig.AuctionStatus.LIVE) {
                notifyAuctionTeamOwners(savedConfig, NotificationType.AUCTION_STARTED,
                        "Auction Paused — " + savedConfig.getSeasonName(),
                        "The auction has been temporarily paused by organizers.", NotificationPriority.NORMAL);
            } else if (newStatus == SportsAuctionConfig.AuctionStatus.COMPLETED) {
                auditService.record(
                    com.manacommunity.api.security.AuditAction.AUCTION_ENDED,
                    com.manacommunity.api.security.AuditModule.AUCTION,
                    "SportsAuctionConfig", String.valueOf(configId),
                    String.valueOf(oldStatus), String.valueOf(newStatus));
                notifyAuctionTeamOwners(savedConfig, NotificationType.AUCTION_COMPLETED,
                        "Auction Completed — " + savedConfig.getSeasonName(),
                        "The auction has concluded. Check your team roster.", NotificationPriority.NORMAL);
            }
        }
        return savedConfig;
    }

    // ── GET CURRENT PLAYER (with bid info) ────────────────────────
    @Override
    @Transactional(readOnly = true)
    public PlayerWithBidResponse getCurrentPlayer(Long configId) {
        if (auctionCacheService != null) {
            return auctionCacheService.getCurrentPlayer(configId, () -> loadCurrentPlayerFromDb(configId));
        }
        return loadCurrentPlayerFromDb(configId);
    }

    private PlayerWithBidResponse loadCurrentPlayerFromDb(Long configId) {
        SportsAuctionConfig config = configRepo.findById(configId).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", configId));

        // First check if a player is already in SELLING state
        java.util.Optional<SportsAuctionPlayer> sellingPlayerOpt = playerRepo.findSellingPlayer(configId);
        
        SportsAuctionPlayer player;
        if (sellingPlayerOpt.isPresent()) {
            player = sellingPlayerOpt.get();
        } else {
            List<SportsAuctionPlayer> queued = playerRepo.findQueuedByConfig(configId);
            if (queued.isEmpty()) {
                throw new AuctionStateException("No more players in queue");
            }
            player = queued.get(0);
        }

        return toPlayerWithBidResponse(config, player);
    }

    private PlayerWithBidResponse toPlayerWithBidResponse(SportsAuctionConfig config, SportsAuctionPlayer player) {
        java.util.Optional<Long> maxBidOpt = bidRepo.findMaxBidForPlayer(player.getId());
        int effectiveBase = (player.getBasePrice() != null && player.getBasePrice() > 0)
                ? player.getBasePrice()
                : config.getBasePrice();
        long currentBid = maxBidOpt.orElse(0L);

        String currentBidTeam = maxBidOpt.isPresent()
            ? bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 1))
                .stream().findFirst()
                .map(b -> b.getTeam().getTeamName())
                .orElse(null)
            : null;

        int nextIncrement = maxBidOpt.isPresent()
                ? config.calculateNextIncrement(currentBid)
                : effectiveBase;
        long nextBid = maxBidOpt.isPresent()
                ? (currentBid + nextIncrement)
                : effectiveBase;

        return new PlayerWithBidResponse(
            player.getId(), player.getPlayerName(), player.getCategory(),
            player.getPlayerRole(), player.getAge(), player.getBasePrice(),
            player.getStatsJson(), currentBid, nextBid, nextIncrement,
            currentBidTeam, player.getQueueOrder(), player.getStatus().name(),
            player.getInnings(), player.getBestBowling(),
            player.getCricheroesId(), player.getCricheroesUrl(), player.getVerifiedAt(),
            resolveProfilePicUrl(player),
            com.manacommunity.api.sports.util.AuctionPlayerFlat.labelFor(player.getUser())
        );
    }

    // ── PLACE BID ─────────────────────────────────────────────────
    @Override
    @Transactional
    public SportsAuctionBid placeBid(BidRequest req, Long biddingUserId) {
        SportsAuctionConfig config = configRepo.findByIdForUpdate(req.configId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", req.configId()));

        // Validate auction is live
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE)
            throw new AuctionStateException("Auction is not LIVE");

        // Per-team bid rate limit (prevents double-click / scripted flooding)
        if (bidRateLimiter != null && !bidRateLimiter.tryAcquireSportsBid(req.configId(), req.teamId())) {
            throw new com.manacommunity.api.exception.ManaCommunityException(
                    "Please wait a moment before placing another bid for this team.",
                    org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                    "BID_RATE_LIMIT");
        }

        // Lock player row to serialize all bids on the same player
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(req.playerId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));

        if (player.getConfig() == null || !player.getConfig().getId().equals(config.getId())) {
            throw new AuctionStateException("Player does not belong to auction config " + config.getId());
        }
        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.QUEUED
                && player.getStatus() != SportsAuctionPlayer.PlayerStatus.SELLING) {
            throw new AuctionStateException("Player " + player.getPlayerName() + " is not open for bidding (status=" + player.getStatus() + ")");
        }

        // Inspect previous leading bid under the player lock, then lock involved teams in deterministic ID order
        SportsAuctionBid previousTopBid = bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 1))
                .stream().findFirst().orElse(null);
        SportsAuctionTeam previousLeader = previousTopBid != null ? previousTopBid.getTeam() : null;
        Long prevTeamId = previousLeader != null ? previousLeader.getId() : null;

        if (prevTeamId != null && prevTeamId.equals(req.teamId()) && !Boolean.TRUE.equals(req.isRtm())) {
            throw new AuctionStateException("This team already holds the highest bid");
        }

        // Lock involved teams in deterministic ID order, then validate squad & budget rules
        SportsAuctionTeam team;
        SportsAuctionTeam lockedPrevTeam = null;
        if (prevTeamId != null && !prevTeamId.equals(req.teamId())) {
            if (prevTeamId < req.teamId()) {
                lockedPrevTeam = teamRepo.findByIdForUpdate(prevTeamId).orElse(null);
                team = teamRepo.findByIdForUpdate(req.teamId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionTeam", req.teamId()));
            } else {
                team = teamRepo.findByIdForUpdate(req.teamId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionTeam", req.teamId()));
                lockedPrevTeam = teamRepo.findByIdForUpdate(prevTeamId).orElse(null);
            }
        } else {
            team = teamRepo.findByIdForUpdate(req.teamId()).orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionTeam", req.teamId()));
        }

        if (team.getConfig() == null || !team.getConfig().getId().equals(config.getId())) {
            throw new AuctionStateException("Team does not belong to auction config " + config.getId());
        }

        // Budget check accounting for already-reserved bids across active auctions/lots
        long sameTeamCredit = (previousTopBid != null && prevTeamId != null && prevTeamId.equals(team.getId()))
                ? previousTopBid.getBidAmount() : 0L;
        long effectiveAvailable = team.getAvailableBudget() + sameTeamCredit;
        assertCanAcquirePlayer(config, player, team, req.bidAmount(), effectiveAvailable, true, true);

        // Minimum bid check (under player lock — serialized per player)
        Long currentMax = bidRepo.findMaxBidForPlayer(player.getId()).orElse(0L);
        int effectiveBase = (player.getBasePrice() != null && player.getBasePrice() > 0)
                ? player.getBasePrice()
                : config.getBasePrice();
        long minRequired = currentMax == 0
            ? effectiveBase
            : currentMax + config.calculateNextIncrement(currentMax);

        if (req.bidAmount() < minRequired)
            throw new AuctionStateException("Bid must be at least ₹" + minRequired
                + ". Increment rule: "
                + (currentMax >= config.getBidIncrementThreshold() ? "₹" + config.getBidIncrementAbove() : "₹" + config.getBidIncrementDefault()));

        // Set player to SELLING if still QUEUED
        if (player.getStatus() == SportsAuctionPlayer.PlayerStatus.QUEUED) {
            player.setStatus(SportsAuctionPlayer.PlayerStatus.SELLING);
            playerRepo.save(player);
        }

        long baseline = currentMax == 0 ? 0L : currentMax;
        int incrementUsed = (int) (req.bidAmount() - baseline);

        SportsAuctionBid bid = SportsAuctionBid.builder()
            .config(config)
            .player(player)
            .team(team)
            .bidAmount(req.bidAmount())
            .incrementUsed(incrementUsed)
            .isRtm(Boolean.TRUE.equals(req.isRtm()))
            .bidByUser(userRepo.getReferenceById(biddingUserId))
            .build();

        // Transfer budget reservation from outbid team (or delta if raising own bid)
        if (lockedPrevTeam != null && previousTopBid != null) {
            long prevRes = lockedPrevTeam.getReservedBudget() != null ? lockedPrevTeam.getReservedBudget() : 0L;
            lockedPrevTeam.setReservedBudget(Math.max(0L, prevRes - previousTopBid.getBidAmount()));
            teamRepo.save(lockedPrevTeam);
        }
        long currentRes = team.getReservedBudget() != null ? team.getReservedBudget() : 0L;
        long newRes = Math.max(0L, currentRes - sameTeamCredit) + req.bidAmount();
        team.setReservedBudget(newRes);
        teamRepo.save(team);

        log.info("Bid placed: player={} team={} amount={}", player.getPlayerName(),
            team.getTeamName(), req.bidAmount());
        SportsAuctionBid saved = bidRepo.save(bid);
        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config)
                .action("BID_PLACED")
                .player(player)
                .team(team)
                .amount(saved.getBidAmount())
                .performedBy(userRepo.getReferenceById(biddingUserId))
                .notes("bidId=" + saved.getId())
                .build());

        if (auctionCacheService != null) {
            auctionCacheService.invalidate(config.getId());
        }
        // Metric: count every accepted bid (after all validation passed). Tagged with
        // RTM vs normal so the live-auction bid rate is visible in Grafana / alarms.
        meterRegistry.counter("auction.bids.placed",
            "rtm", String.valueOf(Boolean.TRUE.equals(req.isRtm()))).increment();
        auditService.record(
            com.manacommunity.api.security.AuditAction.BID_PLACED,
            com.manacommunity.api.security.AuditModule.AUCTION,
            "SportsAuctionPlayer", String.valueOf(player.getId()),
            null,
            "team=" + team.getTeamName() + ", amount=" + req.bidAmount());

        try {
            if (previousLeader != null && previousLeader.getOwnerUser() != null
                    && !previousLeader.getId().equals(team.getId())) {
                Long prevOwnerId = previousLeader.getOwnerUser().getId();
                notificationService.createNotification(
                        prevOwnerId, NotificationType.BID_OUTBID, NotificationCategory.AUCTION,
                        "Outbid on " + player.getPlayerName(),
                        team.getTeamName() + " bid ₹" + req.bidAmount(),
                        null, ReferenceType.AUCTION_PLAYER, player.getId(),
                        NotificationPriority.HIGH, null, null);
                publishAuctionPush("OUTBID", config.getId(), player.getPlayerName(),
                        team.getTeamName(), req.bidAmount(), List.of(prevOwnerId));
            }
        } catch (Exception e) {
            log.warn("Failed to persist outbid notification", e);
        }


        final SportsAuctionBidResponse wsPayload = SportsAuctionBidResponse.builder()
            .id(saved.getId()).configId(config.getId())
            .playerId(player.getId()).teamId(team.getId())
            .teamName(team.getTeamName()).bidAmount(saved.getBidAmount())
            .incrementUsed(saved.getIncrementUsed()).isRtm(saved.getIsRtm())
            .bidByUserId(biddingUserId).bidAt(saved.getBidAt()).build();

        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            auctionWs.broadcastBid(config.getId(), wsPayload);
                        }
                    });
        } else {
            auctionWs.broadcastBid(config.getId(), wsPayload);
        }

        return saved;
    }

    // ── SOLD PLAYER ───────────────────────────────────────────────
    @Override
    @Transactional
    public SportsAuctionPlayer soldPlayer(SoldPlayerRequest req, Long adminUserId) {
        SportsAuctionPlayer unlockedPlayer = playerRepo.findById(req.playerId())
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));
        Long configId = unlockedPlayer.getConfig() != null ? unlockedPlayer.getConfig().getId() : null;
        if (configId == null) throw new AuctionStateException("Player has no auction configuration");
        SportsAuctionConfig lockedConfig = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", configId));
        if (lockedConfig.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE)
            throw new AuctionStateException("Auction is not LIVE");
        // Keep lock order consistent with bidding: auction config, then player, then teams.
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(req.playerId())
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));

        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.SELLING)
            throw new AuctionStateException("Player " + player.getPlayerName() + " cannot be sold in status " + player.getStatus());

        SportsAuctionBid topBid = bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 1))
                .stream().findFirst()
                .orElseThrow(() -> new AuctionStateException("No bids placed for this player"));
        Long soldPrice = topBid.getBidAmount();
        Long topTeamId = topBid.getTeam() != null ? topBid.getTeam().getId() : null;
        boolean rtmRequested = Boolean.TRUE.equals(req.rtmUsed());

        SportsAuctionTeam team;
        SportsAuctionTeam lockedTopTeam = null;
        if (topTeamId != null && !topTeamId.equals(req.teamId())) {
            if (!rtmRequested || !Boolean.TRUE.equals(player.getConfig().getRtmEnabled())) {
                throw new AuctionStateException("Only the highest bidding team can win unless RTM is enabled and exercised");
            }
            if (topTeamId < req.teamId()) {
                lockedTopTeam = teamRepo.findByIdForUpdate(topTeamId).orElse(null);
                team = teamRepo.findByIdForUpdate(req.teamId())
                        .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionTeam", req.teamId()));
            } else {
                team = teamRepo.findByIdForUpdate(req.teamId())
                        .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionTeam", req.teamId()));
                lockedTopTeam = teamRepo.findByIdForUpdate(topTeamId).orElse(null);
            }
        } else {
            team = teamRepo.findByIdForUpdate(req.teamId())
                    .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionTeam", req.teamId()));
        }

        if (player.getConfig() == null || team.getConfig() == null
                || !player.getConfig().getId().equals(team.getConfig().getId())) {
            throw new AuctionStateException("Team does not belong to player's auction config");
        }

        boolean appliedRtm = rtmRequested && Boolean.TRUE.equals(player.getConfig().getRtmEnabled());
        if (appliedRtm && (team.getRtmCardsRemaining() == null || team.getRtmCardsRemaining() <= 0))
            throw new AuctionStateException("This team has no RTM cards remaining");

        if (lockedTopTeam != null) {
            // RTM match: check squad rules, available budget & reserve before releasing outbid team's reservation
            assertCanAcquirePlayer(lockedConfig, player, team, soldPrice, team.getAvailableBudget(), true, true);
            long topRes = lockedTopTeam.getReservedBudget() != null ? lockedTopTeam.getReservedBudget() : 0L;
            lockedTopTeam.setReservedBudget(Math.max(0L, topRes - soldPrice));
            teamRepo.save(lockedTopTeam);
        } else {
            long teamRemaining = team.getRemainingBudget() != null ? team.getRemainingBudget() : 0L;
            assertCanAcquirePlayer(lockedConfig, player, team, soldPrice, teamRemaining, true, false);
            long curReserved = team.getReservedBudget() != null ? team.getReservedBudget() : 0L;
            team.setReservedBudget(Math.max(0L, curReserved - soldPrice));
        }

        return completeSale(player, team, soldPrice, appliedRtm, adminUserId, false);
    }

    /**
     * The end of a sale, once the budget checks have passed and any reservation is released:
     * charge the team, mark the player sold, then log, notify and broadcast it.
     */
    private SportsAuctionPlayer completeSale(SportsAuctionPlayer player, SportsAuctionTeam team, Long soldPrice,
                                             boolean appliedRtm, Long adminUserId, boolean assignedByOrganiser) {
        long currentRem = team.getRemainingBudget() != null ? team.getRemainingBudget() : 0L;
        team.setRemainingBudget(currentRem - soldPrice);
        team.setSpent((team.getSpent() == null ? 0L : team.getSpent()) + soldPrice);
        if (appliedRtm) {
            int rtmLeft = team.getRtmCardsRemaining() != null ? team.getRtmCardsRemaining() : 0;
            team.setRtmCardsRemaining(Math.max(0, rtmLeft - 1));
        }
        teamRepo.save(team);

        player.setStatus(SportsAuctionPlayer.PlayerStatus.SOLD);
        player.setAssignedTeam(team);
        player.setSoldPrice(soldPrice);
        player.setRtmUsed(appliedRtm);
        player.setSoldAt(LocalDateTime.now());

        // Log it
        logRepo.save(SportsAuctionSessionLog.builder()
            .config(player.getConfig())
            .action("PLAYER_SOLD")
            .player(player)
            .team(team)
            .amount(soldPrice)
            .performedBy(userRepo.getReferenceById(adminUserId))
            .notes(player.getPlayerName() + " sold to " + team.getTeamName() + " for ₹" + soldPrice
                    + "; rtmUsed=" + appliedRtm + (assignedByOrganiser ? "; assigned by organiser" : ""))
            .build());

        log.info("SOLD: {} → {} for ₹{}", player.getPlayerName(), team.getTeamName(), soldPrice);
        SportsAuctionPlayer savedPlayer = playerRepo.save(player);
        if (auctionCacheService != null) {
            auctionCacheService.invalidate(player.getConfig().getId());
        }
        if (analyticsCacheService != null) {
            analyticsCacheService.invalidateAll();
        }
        auditService.record(
            com.manacommunity.api.security.AuditAction.PLAYER_SOLD,
            com.manacommunity.api.security.AuditModule.AUCTION,
            "SportsAuctionPlayer", String.valueOf(player.getId()),
            null,
            "soldTo=" + team.getTeamName() + ", price=" + soldPrice);

        try {
            if (team.getOwnerUser() != null && team.getOwnerUser().getId() != null) {
                Long ownerId = team.getOwnerUser().getId();
                notificationService.createNotification(
                        ownerId, NotificationType.PLAYER_SOLD, NotificationCategory.AUCTION,
                        player.getPlayerName() + " sold to " + team.getTeamName(),
                        "Acquired for ₹" + soldPrice + " | Budget remaining: ₹" + team.getRemainingBudget(),
                        null, ReferenceType.AUCTION_PLAYER, player.getId(),
                        NotificationPriority.HIGH, null, null);
                publishAuctionPush("PLAYER_SOLD", player.getConfig().getId(), player.getPlayerName(),
                        team.getTeamName(), soldPrice, List.of(ownerId));
            }
        } catch (Exception e) {
            log.warn("Failed to persist player-sold notification", e);
        }


        auctionWs.broadcastPlayerSold(player.getConfig().getId(),
            new SportsAuctionWebSocketService.PlayerSoldPayload(
                player.getId(), player.getPlayerName(),
                team.getId(), team.getTeamName(), soldPrice,
                player.getCategory(), player.getPlayerRole()));

        if (chatService != null && player.getUser() != null && player.getUser().getId() != null
                && team.getTeamName() != null && !team.getTeamName().isBlank()) {
            try {
                AppUser primary = team.getOwnerUser() != null ? team.getOwnerUser() : player.getUser();
                com.manacommunity.api.model.Community comm = team.getCommunity() != null
                        ? team.getCommunity()
                        : (player.getConfig() != null ? player.getConfig().getCommunity() : null);
                chatService.ensureGroupForCommunity(
                        comm, primary, team.getTeamName(), List.of(player.getUser().getId()));
            } catch (Exception e) {
                log.warn("Failed to sync sold player {} into squad group chat for team {}",
                        player.getId(), team.getId(), e);
            }
        }

        return savedPlayer;
    }

    // ── ASSIGN PLAYER (organiser picks the team and the amount) ───
    @Override
    @Transactional
    public SportsAuctionPlayer assignPlayer(AssignPlayerRequest req, Long adminUserId) {
        SportsAuctionPlayer unlockedPlayer = playerRepo.findById(req.playerId())
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));
        Long configId = unlockedPlayer.getConfig() != null ? unlockedPlayer.getConfig().getId() : null;
        if (configId == null) throw new AuctionStateException("Player has no auction configuration");
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE)
            throw new AuctionStateException("Auction is not LIVE");
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(req.playerId())
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));

        if (!List.of(SportsAuctionPlayer.PlayerStatus.SELLING, SportsAuctionPlayer.PlayerStatus.QUEUED,
                SportsAuctionPlayer.PlayerStatus.PASSED).contains(player.getStatus()))
            throw new AuctionStateException("Player " + player.getPlayerName() + " cannot be assigned in status " + player.getStatus());

        long amount = req.amount();
        int effectiveBase = (player.getBasePrice() != null && player.getBasePrice() > 0)
                ? player.getBasePrice() : config.getBasePrice();
        if (amount < effectiveBase)
            throw new AuctionStateException("The amount must be at least the base price of ₹" + effectiveBase);

        // A leading bid on the player on the block holds part of a team's budget; it is released
        // because the player is going to the team and amount the organiser entered instead.
        SportsAuctionBid topBid = bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 1))
                .stream().findFirst().orElse(null);
        Long topTeamId = topBid != null && topBid.getTeam() != null ? topBid.getTeam().getId() : null;

        // Lock teams in id order, like bidding does.
        java.util.TreeSet<Long> teamIds = new java.util.TreeSet<>();
        teamIds.add(req.teamId());
        if (topTeamId != null) teamIds.add(topTeamId);
        java.util.Map<Long, SportsAuctionTeam> locked = new java.util.HashMap<>();
        for (Long id : teamIds) {
            locked.put(id, teamRepo.findByIdForUpdate(id)
                    .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionTeam", id)));
        }
        SportsAuctionTeam team = locked.get(req.teamId());
        if (team.getConfig() == null || !team.getConfig().getId().equals(configId))
            throw new AuctionStateException("Team does not belong to player's auction config");

        long topBidCredit = (topBid != null && topTeamId != null && topTeamId.equals(team.getId()))
                ? topBid.getBidAmount() : 0L;
        assertCanAcquirePlayer(config, player, team, amount, team.getAvailableBudget() + topBidCredit, true, true);

        if (topBid != null && topTeamId != null) {
            SportsAuctionTeam topTeam = locked.get(topTeamId);
            long reserved = topTeam.getReservedBudget() != null ? topTeam.getReservedBudget() : 0L;
            topTeam.setReservedBudget(Math.max(0L, reserved - topBid.getBidAmount()));
            teamRepo.save(topTeam);
        }

        return completeSale(player, team, amount, false, adminUserId, true);
    }

    // ── EDIT / DELETE LAST BID ────────────────────────────────────
    @Override
    @Transactional
    public SportsAuctionBid editLastBid(EditLastBidRequest req, Long adminUserId) {
        SportsAuctionPlayer unlockedPlayer = playerRepo.findById(req.playerId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));
        Long configId = unlockedPlayer.getConfig() != null ? unlockedPlayer.getConfig().getId() : null;
        if (configId == null) throw new AuctionStateException("Player has no auction configuration");
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new AuctionStateException("Auction is not LIVE");
        }
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(req.playerId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));
        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.SELLING) {
            throw new AuctionStateException("Only a player currently on the block (SELLING) can have their last bid edited");
        }

        List<SportsAuctionBid> topTwo = bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 2));
        if (topTwo.isEmpty()) {
            throw new AuctionStateException("No bids exist on " + player.getPlayerName() + " to edit");
        }
        SportsAuctionBid lastBid = topTwo.get(0);
        SportsAuctionBid prevBid = topTwo.size() > 1 ? topTwo.get(1) : null;
        boolean rtmUsed = req.rtmUsed() != null ? req.rtmUsed() : Boolean.TRUE.equals(lastBid.getIsRtm());

        Long prevBidTeamId = prevBid != null && prevBid.getTeam() != null ? prevBid.getTeam().getId() : null;
        if (prevBidTeamId != null && prevBidTeamId.equals(req.teamId()) && !rtmUsed) {
            throw new AuctionStateException("This team already holds the previous highest bid");
        }

        int effectiveBase = (player.getBasePrice() != null && player.getBasePrice() > 0)
                ? player.getBasePrice() : config.getBasePrice();
        long minRequired = prevBid == null
                ? effectiveBase
                : prevBid.getBidAmount() + config.calculateNextIncrement(prevBid.getBidAmount());
        if (req.bidAmount() < minRequired) {
            throw new AuctionStateException("Bid must be at least ₹" + minRequired);
        }

        Long oldTeamId = lastBid.getTeam() != null ? lastBid.getTeam().getId() : null;
        java.util.TreeSet<Long> teamIds = new java.util.TreeSet<>();
        teamIds.add(req.teamId());
        if (oldTeamId != null) teamIds.add(oldTeamId);
        Map<Long, SportsAuctionTeam> locked = new HashMap<>();
        for (Long id : teamIds) {
            locked.put(id, teamRepo.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", id)));
        }
        SportsAuctionTeam oldTeam = oldTeamId != null ? locked.get(oldTeamId) : null;
        SportsAuctionTeam newTeam = locked.get(req.teamId());
        if (newTeam.getConfig() == null || !configId.equals(newTeam.getConfig().getId())) {
            throw new AuctionStateException("Team does not belong to auction config " + configId);
        }

        long oldAmount = lastBid.getBidAmount() != null ? lastBid.getBidAmount() : 0L;
        if (oldTeam != null) {
            long oldRes = oldTeam.getReservedBudget() != null ? oldTeam.getReservedBudget() : 0L;
            oldTeam.setReservedBudget(Math.max(0L, oldRes - oldAmount));
        }

        assertCanAcquirePlayer(config, player, newTeam, req.bidAmount(), newTeam.getAvailableBudget(), true, true);

        if (oldTeam != null && !oldTeam.getId().equals(newTeam.getId())) {
            teamRepo.save(oldTeam);
        }
        long newRes = newTeam.getReservedBudget() != null ? newTeam.getReservedBudget() : 0L;
        newTeam.setReservedBudget(newRes + req.bidAmount());
        teamRepo.save(newTeam);

        long baseline = prevBid == null ? 0L : prevBid.getBidAmount();
        lastBid.setTeam(newTeam);
        lastBid.setBidAmount(req.bidAmount());
        lastBid.setIncrementUsed((int) (req.bidAmount() - baseline));
        lastBid.setIsRtm(rtmUsed);
        lastBid.setBidByUser(userRepo.getReferenceById(adminUserId));
        SportsAuctionBid saved = bidRepo.save(lastBid);

        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config)
                .action("BID_EDITED")
                .player(player)
                .team(newTeam)
                .amount(saved.getBidAmount())
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes("bidId=" + saved.getId()
                        + "; previousTeam=" + (oldTeam != null ? oldTeam.getTeamName() : "none")
                        + "; previousAmount=" + oldAmount)
                .build());

        invalidateAuctionCaches(configId);
        auditService.record(
                AuditAction.BID_PLACED,
                AuditModule.AUCTION,
                "SportsAuctionPlayer", String.valueOf(player.getId()),
                "amount=" + oldAmount,
                "editedTeam=" + newTeam.getTeamName() + ", amount=" + saved.getBidAmount());

        SportsAuctionBidResponse wsPayload = SportsAuctionBidResponse.builder()
                .id(saved.getId()).configId(configId)
                .playerId(player.getId()).teamId(newTeam.getId())
                .teamName(newTeam.getTeamName()).bidAmount(saved.getBidAmount())
                .incrementUsed(saved.getIncrementUsed()).isRtm(saved.getIsRtm())
                .bidByUserId(adminUserId).bidAt(saved.getBidAt()).build();
        afterCommitOrNow(() -> auctionWs.broadcastBidEdited(configId, wsPayload));
        return saved;
    }

    @Override
    @Transactional
    public PlayerWithBidResponse deleteLastBid(Long playerId, Long adminUserId) {
        SportsAuctionPlayer unlockedPlayer = playerRepo.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        Long configId = unlockedPlayer.getConfig() != null ? unlockedPlayer.getConfig().getId() : null;
        if (configId == null) throw new AuctionStateException("Player has no auction configuration");
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new AuctionStateException("Auction is not LIVE");
        }
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.SELLING) {
            throw new AuctionStateException("Only a player currently on the block (SELLING) can have their last bid removed");
        }

        List<SportsAuctionBid> topTwo = bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 2));
        if (topTwo.isEmpty()) {
            throw new AuctionStateException("No bids exist on " + player.getPlayerName() + " to remove");
        }
        SportsAuctionBid lastBid = topTwo.get(0);
        SportsAuctionTeam removedTeam = lastBid.getTeam();
        long removedAmount = lastBid.getBidAmount() != null ? lastBid.getBidAmount() : 0L;
        bidRepo.delete(lastBid);
        bidRepo.flush();
        restoreReservedBudgets(configId);

        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config)
                .action("BID_REMOVED")
                .player(player)
                .team(removedTeam)
                .amount(removedAmount)
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes("bidId=" + lastBid.getId())
                .build());

        invalidateAuctionCaches(configId);
        PlayerWithBidResponse updated = toPlayerWithBidResponse(config, player);
        afterCommitOrNow(() -> auctionWs.broadcastPlayerPicked(configId, updated));
        return updated;
    }

    // ── EDIT / REASSIGN OR REQUEUE SOLD PLAYER ────────────────────
    @Override
    @Transactional
    public SportsAuctionPlayer updateSoldPlayer(UpdateSoldPlayerRequest req, Long adminUserId) {
        SportsAuctionPlayer unlockedPlayer = playerRepo.findById(req.playerId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));
        Long configId = unlockedPlayer.getConfig() != null ? unlockedPlayer.getConfig().getId() : null;
        if (configId == null) throw new AuctionStateException("Player has no auction configuration");
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE
                && config.getStatus() != SportsAuctionConfig.AuctionStatus.ACTIVE) {
            throw new AuctionStateException("Sold player can only be edited while auction is LIVE or ACTIVE");
        }
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(req.playerId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", req.playerId()));
        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.SOLD || player.getAssignedTeam() == null) {
            throw new AuctionStateException("Player " + player.getPlayerName() + " is not currently SOLD to a team");
        }

        int effectiveBase = (player.getBasePrice() != null && player.getBasePrice() > 0)
                ? player.getBasePrice() : config.getBasePrice();
        if (req.soldPrice() < effectiveBase) {
            throw new AuctionStateException("The amount must be at least the base price of ₹" + effectiveBase);
        }

        Long oldTeamId = player.getAssignedTeam().getId();
        java.util.TreeSet<Long> teamIds = new java.util.TreeSet<>();
        teamIds.add(oldTeamId);
        teamIds.add(req.teamId());
        Map<Long, SportsAuctionTeam> locked = new HashMap<>();
        for (Long id : teamIds) {
            locked.put(id, teamRepo.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", id)));
        }
        SportsAuctionTeam oldTeam = locked.get(oldTeamId);
        SportsAuctionTeam newTeam = locked.get(req.teamId());
        if (newTeam.getConfig() == null || !configId.equals(newTeam.getConfig().getId())) {
            throw new AuctionStateException("Team does not belong to player's auction config");
        }

        long oldPrice = player.getSoldPrice() != null ? player.getSoldPrice() : 0L;
        boolean wasRtm = Boolean.TRUE.equals(player.getRtmUsed());
        boolean sameTeam = oldTeamId.equals(req.teamId());

        // Refund the previous team first so same-team price edits or cross-team transfers validate cleanly.
        long oldRem = oldTeam.getRemainingBudget() != null ? oldTeam.getRemainingBudget() : 0L;
        long oldSpent = oldTeam.getSpent() != null ? oldTeam.getSpent() : 0L;
        long oldTotal = oldTeam.getTotalBudget() != null ? oldTeam.getTotalBudget() : Long.MAX_VALUE;
        oldTeam.setRemainingBudget(Math.min(oldTotal, oldRem + oldPrice));
        oldTeam.setSpent(Math.max(0L, oldSpent - oldPrice));
        if (wasRtm) {
            int oldRtm = oldTeam.getRtmCardsRemaining() != null ? oldTeam.getRtmCardsRemaining() : 0;
            oldTeam.setRtmCardsRemaining(Math.min(2, oldRtm + 1));
        }

        boolean appliedRtm = Boolean.TRUE.equals(req.rtmUsed()) && Boolean.TRUE.equals(config.getRtmEnabled());
        if (appliedRtm && (newTeam.getRtmCardsRemaining() == null || newTeam.getRtmCardsRemaining() <= 0)) {
            throw new AuctionStateException("This team has no RTM cards remaining");
        }

        if (!sameTeam) {
            assertCanAcquirePlayer(config, player, newTeam, req.soldPrice(), newTeam.getAvailableBudget(), true, true);
        } else {
            if (newTeam.getAvailableBudget() < req.soldPrice()) {
                throw new AuctionStateException("Team budget insufficient. Available: ₹" + newTeam.getAvailableBudget());
            }
            if (SquadLimitRule.isActive(config.getSquadLimit())) {
                long acquiredIncludingThis = playerRepo.countByAssignedTeamIdAndStatusIn(newTeam.getId(),
                        List.of(SportsAuctionPlayer.PlayerStatus.SOLD, SportsAuctionPlayer.PlayerStatus.RETAINED));
                long acquiredBeforeThis = Math.max(0L, acquiredIncludingThis - 1);
                int reserveBase = config.getBasePrice() != null && config.getBasePrice() > 0
                        ? config.getBasePrice() : effectiveBase;
                long reserve = SquadLimitRule.mandatoryReserveForRemainingSlots(
                        config.getSquadLimit(), acquiredBeforeThis, reserveBase);
                long maxAllowed = Math.max(0L, newTeam.getAvailableBudget() - reserve);
                if (req.soldPrice() > maxAllowed) {
                    long remainingAfterThis = Math.max(0L, config.getSquadLimit() - acquiredBeforeThis - 1);
                    throw new AuctionStateException("Team must keep ₹" + reserve + " in reserve for "
                            + remainingAfterThis + " remaining required player(s) (minimum ₹" + reserveBase
                            + " each). Maximum bid allowed: ₹" + maxAllowed);
                }
            }
        }

        if (!sameTeam) {
            teamRepo.save(oldTeam);
        }
        long newRem = newTeam.getRemainingBudget() != null ? newTeam.getRemainingBudget() : 0L;
        long newSpent = newTeam.getSpent() != null ? newTeam.getSpent() : 0L;
        newTeam.setRemainingBudget(newRem - req.soldPrice());
        newTeam.setSpent(newSpent + req.soldPrice());
        if (appliedRtm) {
            int newRtm = newTeam.getRtmCardsRemaining() != null ? newTeam.getRtmCardsRemaining() : 0;
            newTeam.setRtmCardsRemaining(Math.max(0, newRtm - 1));
        }
        teamRepo.save(newTeam);

        player.setAssignedTeam(newTeam);
        player.setSoldPrice(req.soldPrice());
        player.setRtmUsed(appliedRtm);
        player.setSoldAt(LocalDateTime.now());
        SportsAuctionPlayer savedPlayer = playerRepo.save(player);

        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config)
                .action("PLAYER_SALE_UPDATED")
                .player(savedPlayer)
                .team(newTeam)
                .amount(req.soldPrice())
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes(savedPlayer.getPlayerName() + " updated: "
                        + oldTeam.getTeamName() + " (₹" + oldPrice + ") → "
                        + newTeam.getTeamName() + " (₹" + req.soldPrice() + "); rtmUsed=" + appliedRtm)
                .build());

        invalidateAuctionCaches(configId);
        auditService.record(
                AuditAction.PLAYER_SOLD,
                AuditModule.AUCTION,
                "SportsAuctionPlayer", String.valueOf(savedPlayer.getId()),
                "team=" + oldTeam.getTeamName() + ", price=" + oldPrice,
                "team=" + newTeam.getTeamName() + ", price=" + req.soldPrice());

        SportsAuctionWebSocketService.PlayerSaleUpdatedPayload payload =
                new SportsAuctionWebSocketService.PlayerSaleUpdatedPayload(
                        savedPlayer.getId(), savedPlayer.getPlayerName(),
                        oldTeam.getId(), oldTeam.getTeamName(), oldPrice,
                        newTeam.getId(), newTeam.getTeamName(), req.soldPrice());
        afterCommitOrNow(() -> auctionWs.broadcastSaleUpdated(configId, payload));

        if (!sameTeam && chatService != null && savedPlayer.getUser() != null && savedPlayer.getUser().getId() != null
                && newTeam.getTeamName() != null && !newTeam.getTeamName().isBlank()) {
            try {
                AppUser primary = newTeam.getOwnerUser() != null ? newTeam.getOwnerUser() : savedPlayer.getUser();
                com.manacommunity.api.model.Community comm = newTeam.getCommunity() != null
                        ? newTeam.getCommunity() : config.getCommunity();
                chatService.ensureGroupForCommunity(
                        comm, primary, newTeam.getTeamName(), List.of(savedPlayer.getUser().getId()));
            } catch (Exception e) {
                log.warn("Failed to sync reassigned player {} into squad chat for team {}",
                        savedPlayer.getId(), newTeam.getId(), e);
            }
        }
        return savedPlayer;
    }

    @Override
    @Transactional
    public SportsAuctionPlayer requeueSoldPlayer(Long playerId, Long adminUserId) {
        SportsAuctionPlayer unlockedPlayer = playerRepo.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        Long configId = unlockedPlayer.getConfig() != null ? unlockedPlayer.getConfig().getId() : null;
        if (configId == null) throw new AuctionStateException("Player has no auction configuration");
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE
                && config.getStatus() != SportsAuctionConfig.AuctionStatus.ACTIVE) {
            throw new AuctionStateException("Sold player can only be returned to queue while auction is LIVE or ACTIVE");
        }
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.SOLD || player.getAssignedTeam() == null) {
            throw new AuctionStateException("Player " + player.getPlayerName() + " is not currently SOLD");
        }

        SportsAuctionTeam oldTeam = teamRepo.findByIdForUpdate(player.getAssignedTeam().getId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", player.getAssignedTeam().getId()));
        long oldPrice = player.getSoldPrice() != null ? player.getSoldPrice() : 0L;
        long oldRem = oldTeam.getRemainingBudget() != null ? oldTeam.getRemainingBudget() : 0L;
        long oldSpent = oldTeam.getSpent() != null ? oldTeam.getSpent() : 0L;
        long oldTotal = oldTeam.getTotalBudget() != null ? oldTeam.getTotalBudget() : Long.MAX_VALUE;
        oldTeam.setRemainingBudget(Math.min(oldTotal, oldRem + oldPrice));
        oldTeam.setSpent(Math.max(0L, oldSpent - oldPrice));
        if (Boolean.TRUE.equals(player.getRtmUsed())) {
            int oldRtm = oldTeam.getRtmCardsRemaining() != null ? oldTeam.getRtmCardsRemaining() : 0;
            oldTeam.setRtmCardsRemaining(Math.min(2, oldRtm + 1));
        }
        teamRepo.save(oldTeam);

        int maxOrder = playerRepo.findQueuedByConfig(configId)
                .stream().mapToInt(SportsAuctionPlayer::getQueueOrder).max().orElse(0);
        player.setStatus(SportsAuctionPlayer.PlayerStatus.QUEUED);
        player.setQueueOrder(maxOrder + 1);
        player.setAssignedTeam(null);
        player.setSoldPrice(null);
        player.setRtmUsed(false);
        player.setSoldAt(null);
        SportsAuctionPlayer savedPlayer = playerRepo.save(player);

        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config)
                .action("PLAYER_SALE_REVERTED")
                .player(savedPlayer)
                .team(oldTeam)
                .amount(oldPrice)
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes(savedPlayer.getPlayerName() + " returned from " + oldTeam.getTeamName() + " to QUEUED; refunded ₹" + oldPrice)
                .build());

        invalidateAuctionCaches(configId);
        SportsAuctionWebSocketService.PlayerSaleRevertedPayload payload =
                new SportsAuctionWebSocketService.PlayerSaleRevertedPayload(
                        savedPlayer.getId(), savedPlayer.getPlayerName(),
                        oldTeam.getId(), oldTeam.getTeamName(), oldPrice, savedPlayer.getQueueOrder());
        afterCommitOrNow(() -> auctionWs.broadcastSaleReverted(configId, payload));
        return savedPlayer;
    }

    private void afterCommitOrNow(Runnable action) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            action.run();
                        }
                    });
        } else {
            action.run();
        }
    }

    private void publishAuctionPush(String type, Long auctionId, String playerName,
                                  String teamName, Long amount, List<Long> recipientUserIds) {
        if (sqsMessagePublisher == null || sqsProperties == null) return;
        var payload = new com.manacommunity.api.sports.sqs.AuctionNotificationSqsHandler.AuctionPushPayload(
                type, auctionId, playerName, teamName, amount, recipientUserIds);
        sqsMessagePublisher.publishAfterCommit(
                sqsProperties.getQueues().getAuctionNotifications(),
                type,
                payload,
                auctionNotificationSqsHandler != null ? () -> auctionNotificationSqsHandler.deliverPush(payload) : null
        );
    }

    // ── PASS PLAYER ───────────────────────────────────────────────
    @Override
    @Transactional
    public SportsAuctionPlayer passPlayer(Long playerId, Long adminUserId) {
        SportsAuctionPlayer unlockedPlayer = playerRepo.findById(playerId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionPlayer", playerId));
        Long configId = unlockedPlayer.getConfig() != null ? unlockedPlayer.getConfig().getId() : null;
        if (configId == null) throw new AuctionStateException("Player has no auction configuration");
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE)
            throw new AuctionStateException("Auction is not LIVE");
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(playerId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionPlayer", playerId));
        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.SELLING)
            throw new AuctionStateException("Player " + player.getPlayerName() + " cannot be passed in status " + player.getStatus());

        bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 1)).stream().findFirst().ifPresent(topBid -> {
            if (topBid.getTeam() != null) {
                teamRepo.findByIdForUpdate(topBid.getTeam().getId()).ifPresent(leadingTeam -> {
                    long curRes = leadingTeam.getReservedBudget() != null ? leadingTeam.getReservedBudget() : 0L;
                    leadingTeam.setReservedBudget(Math.max(0L, curRes - topBid.getBidAmount()));
                    teamRepo.save(leadingTeam);
                });
            }
        });

        int previousQueueOrder = player.getQueueOrder();
        if (config.getUnsoldRule() == SportsAuctionConfig.UnsoldRule.ROTATION_AUCTION) {
            // Rotation: move player to end of queue
            int maxOrder = playerRepo.findQueuedByConfig(config.getId())
                .stream().mapToInt(SportsAuctionPlayer::getQueueOrder).max().orElse(0);
            player.setQueueOrder(maxOrder + 1);
            player.setStatus(SportsAuctionPlayer.PlayerStatus.QUEUED);
        } else {
            player.setStatus(SportsAuctionPlayer.PlayerStatus.PASSED);
        }

        logRepo.save(SportsAuctionSessionLog.builder()
            .config(config).action("PLAYER_PASSED").player(player)
            .notes("previousQueueOrder=" + previousQueueOrder)
            .performedBy(userRepo.getReferenceById(adminUserId)).build());

        SportsAuctionPlayer saved = playerRepo.save(player);
        if (auctionCacheService != null) {
            auctionCacheService.invalidate(config.getId());
        }

        auctionWs.broadcastPlayerPassed(config.getId(),
            new SportsAuctionWebSocketService.PlayerPassedPayload(
                player.getId(), player.getPlayerName(),
                player.getStatus().name(), player.getQueueOrder()));

        return saved;
    }

    @Override
    @Transactional
    public SportsAuctionUndoResponse undoLastAction(Long configId, Long adminUserId) {
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new AuctionStateException("Undo is available only while the auction is live");
        }

        List<SportsAuctionSessionLog> logs = logRepo.findByConfigIdOrderByIdDesc(configId);
        Set<Long> alreadyUndoneLogIds = new HashSet<>();
        for (SportsAuctionSessionLog logEntry : logs) {
            if ("AUCTION_UNDO".equals(logEntry.getAction())) {
                Long undoneId = readLongNoteValue(logEntry.getNotes(), "undoLogId");
                if (undoneId != null) alreadyUndoneLogIds.add(undoneId);
            }
        }

        SportsAuctionSessionLog target = logs.stream()
                .filter(entry -> !"AUCTION_UNDO".equals(entry.getAction()))
                .filter(entry -> !alreadyUndoneLogIds.contains(entry.getId()))
                .findFirst()
                .orElseThrow(() -> new AuctionStateException("There is no auction action available to undo"));

        String action = target.getAction();
        if (!Set.of("BID_PLACED", "PLAYER_SOLD", "PLAYER_PASSED").contains(action)) {
            throw new AuctionStateException("The latest auction action (" + action + ") cannot be undone safely");
        }
        if (target.getPlayer() == null) {
            throw new AuctionStateException("The latest auction action has no player to restore");
        }

        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(target.getPlayer().getId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", target.getPlayer().getId()));
        if (player.getConfig() == null || !configId.equals(player.getConfig().getId())) {
            throw new AuctionStateException("The latest action belongs to a different auction");
        }

        Long rtmTeamId = null;
        boolean rtmCardRestored = false;
        if ("BID_PLACED".equals(action)) {
            Long bidId = readLongNoteValue(target.getNotes(), "bidId");
            if (bidId == null || player.getStatus() != SportsAuctionPlayer.PlayerStatus.SELLING) {
                throw new AuctionStateException("This bid cannot be undone because the live player state has changed");
            }
            SportsAuctionBid bid = bidRepo.findById(bidId)
                    .orElseThrow(() -> new AuctionStateException("The bid was already removed"));
            if (bid.getPlayer() == null || !player.getId().equals(bid.getPlayer().getId())) {
                throw new AuctionStateException("The latest bid belongs to a different player");
            }
            SportsAuctionBid topBid = bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 1))
                    .stream().findFirst()
                    .orElseThrow(() -> new AuctionStateException("There are no bids left to undo"));
            if (!bidId.equals(topBid.getId())) {
                throw new AuctionStateException("A newer bid exists; undo that bid first");
            }
            bidRepo.delete(bid);
        } else if ("PLAYER_SOLD".equals(action)) {
            if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.SOLD
                    || target.getTeam() == null || player.getAssignedTeam() == null
                    || !target.getTeam().getId().equals(player.getAssignedTeam().getId())
                    || target.getAmount() == null || !target.getAmount().equals(player.getSoldPrice())) {
                throw new AuctionStateException("This sale cannot be undone because the player or team state has changed");
            }
            SportsAuctionTeam winningTeam = teamRepo.findByIdForUpdate(target.getTeam().getId())
                    .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", target.getTeam().getId()));
            long salePrice = target.getAmount();
            long remaining = winningTeam.getRemainingBudget() == null ? 0L : winningTeam.getRemainingBudget();
            long spent = winningTeam.getSpent() == null ? 0L : winningTeam.getSpent();
            long totalBudget = winningTeam.getTotalBudget() == null ? Long.MAX_VALUE : winningTeam.getTotalBudget();
            if (spent < salePrice || remaining + salePrice > totalBudget) {
                throw new AuctionStateException("Team budget no longer matches this sale; undo was stopped to protect accounting");
            }
            winningTeam.setRemainingBudget(remaining + salePrice);
            winningTeam.setSpent(spent - salePrice);
            if (Boolean.TRUE.equals(player.getRtmUsed()))
                winningTeam.setRtmCardsRemaining(Math.min(2, (winningTeam.getRtmCardsRemaining() == null ? 0 : winningTeam.getRtmCardsRemaining()) + 1));
            teamRepo.save(winningTeam);
            rtmTeamId = Boolean.TRUE.equals(player.getRtmUsed()) ? winningTeam.getId() : null;
            rtmCardRestored = rtmTeamId != null;
            player.setStatus(SportsAuctionPlayer.PlayerStatus.SELLING);
            player.setAssignedTeam(null);
            player.setSoldPrice(null);
            player.setRtmUsed(false);
            player.setSoldAt(null);
        } else {
            Long previousQueueOrder = readLongNoteValue(target.getNotes(), "previousQueueOrder");
            if (previousQueueOrder == null) {
                throw new AuctionStateException("This older pass action has no saved queue position and cannot be undone safely");
            }
            if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.PASSED
                    && player.getStatus() != SportsAuctionPlayer.PlayerStatus.QUEUED
                    && player.getStatus() != SportsAuctionPlayer.PlayerStatus.SELLING) {
                throw new AuctionStateException("This pass cannot be undone because the player state has changed");
            }
            player.setStatus(SportsAuctionPlayer.PlayerStatus.SELLING);
            player.setQueueOrder(Math.toIntExact(previousQueueOrder));
        }

        // A sale/pass normally advances to the next player immediately. Re-queue that
        // unbid player before restoring the previous player as the sole live player.
        if (!"BID_PLACED".equals(action)) {
            List<SportsAuctionPlayer> sellingPlayers = playerRepo.findByConfigIdAndStatusOrderByQueueOrderAsc(
                    configId, SportsAuctionPlayer.PlayerStatus.SELLING);
            for (SportsAuctionPlayer selling : sellingPlayers) {
                if (selling.getId().equals(player.getId())) continue;
                SportsAuctionPlayer nextPlayer = playerRepo.findByIdForUpdate(selling.getId())
                        .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", selling.getId()));
                if (!bidRepo.findTopBidsForPlayer(nextPlayer.getId(), PageRequest.of(0, 1)).isEmpty()) {
                    throw new AuctionStateException("The next player already has bids; undo those bids before undoing this result");
                }
                nextPlayer.setStatus(SportsAuctionPlayer.PlayerStatus.QUEUED);
                playerRepo.save(nextPlayer);
            }
        }

        playerRepo.save(player);
        restoreReservedBudgets(configId);
        PlayerWithBidResponse restoredCurrentPlayer = toPlayerWithBidResponse(config, player);
        SportsAuctionSessionLog undoLog = logRepo.save(SportsAuctionSessionLog.builder()
                .config(config)
                .action("AUCTION_UNDO")
                .player(player)
                .team(rtmTeamId != null ? teamRepo.getReferenceById(rtmTeamId) : target.getTeam())
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes("undoLogId=" + target.getId() + "; undoneAction=" + action)
                .build());

        invalidateAuctionCaches(configId);
        SportsAuctionUndoResponse response = new SportsAuctionUndoResponse(
                undoLog.getId(), target.getId(), action, player.getId(), player.getPlayerName(),
                rtmTeamId, rtmCardRestored, restoredCurrentPlayer);
        SportsAuctionWebSocketService.PlayerUndoPayload payload = new SportsAuctionWebSocketService.PlayerUndoPayload(
                response.undoLogId(), response.undoneLogId(), response.undoneAction(), response.playerId(),
                response.playerName(), response.rtmTeamId(), response.rtmCardRestored(), response.currentPlayer());
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            auctionWs.broadcastPlayerUndone(configId, payload);
                        }
                    });
        } else {
            auctionWs.broadcastPlayerUndone(configId, payload);
        }
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public List<com.manacommunity.api.sports.dto.SportsAuctionActionResponse> getActionHistory(Long configId) {
        return logRepo.findRecentByConfigId(configId, PageRequest.of(0, 50)).stream()
                .map(entry -> new com.manacommunity.api.sports.dto.SportsAuctionActionResponse(
                        entry.getId(), entry.getAction(),
                        entry.getPlayer() != null ? entry.getPlayer().getId() : null,
                        entry.getPlayer() != null ? entry.getPlayer().getPlayerName() : null,
                        entry.getTeam() != null ? entry.getTeam().getId() : null,
                        entry.getTeam() != null ? entry.getTeam().getTeamName() : null,
                        entry.getAmount(),
                        entry.getPerformedBy() != null ? entry.getPerformedBy().getUsername() : null,
                        entry.getNotes(), entry.getLoggedAt()))
                .toList();
    }

    private void restoreReservedBudgets(Long configId) {
        Map<Long, Long> reservationsByTeam = new HashMap<>();
        List<SportsAuctionPlayer> sellingPlayers = playerRepo.findByConfigIdAndStatusOrderByQueueOrderAsc(
                configId, SportsAuctionPlayer.PlayerStatus.SELLING);
        for (SportsAuctionPlayer sellingPlayer : sellingPlayers) {
            bidRepo.findTopBidsForPlayer(sellingPlayer.getId(), PageRequest.of(0, 1)).stream()
                    .filter(bid -> bid.getTeam() != null)
                    .forEach(bid -> reservationsByTeam.merge(
                            bid.getTeam().getId(), bid.getBidAmount() == null ? 0L : bid.getBidAmount(), Long::sum));
        }

        teamRepo.findByConfigIdOrderByTeamName(configId).stream()
                .sorted(Comparator.comparing(SportsAuctionTeam::getId))
                .forEach(teamSummary -> {
                    SportsAuctionTeam team = teamRepo.findByIdForUpdate(teamSummary.getId())
                            .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", teamSummary.getId()));
                    team.setReservedBudget(reservationsByTeam.getOrDefault(team.getId(), 0L));
                    teamRepo.save(team);
                });
    }

    private Long readLongNoteValue(String notes, String key) {
        if (notes == null || key == null) return null;
        String marker = key + "=";
        for (String part : notes.split("[;\\s]+")) {
            if (part.startsWith(marker)) {
                try {
                    return Long.parseLong(part.substring(marker.length()));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    @Override
    @Transactional
    public SportsAuctionPlayer withdrawPlayer(Long playerId, Long adminUserId) {
        SportsAuctionPlayer player = playerRepo.findByIdForUpdate(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        if (player.getStatus() == SportsAuctionPlayer.PlayerStatus.WITHDRAWN) {
            throw new AuctionStateException("Player " + player.getPlayerName() + " has already been withdrawn");
        }

        SportsAuctionConfig config = player.getConfig();
        boolean wasSold = player.getStatus() == SportsAuctionPlayer.PlayerStatus.SOLD;
        SportsAuctionTeam refundTeam = null;
        long refundAmount = 0L;

        if (wasSold) {
            if (player.getAssignedTeam() == null || player.getSoldPrice() == null || player.getSoldPrice() < 0) {
                throw new AuctionStateException("Cannot refund this sold player because sale accounting is incomplete");
            }
            refundTeam = teamRepo.findByIdForUpdate(player.getAssignedTeam().getId())
                    .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", player.getAssignedTeam().getId()));
            refundAmount = player.getSoldPrice();
            long totalBudget = refundTeam.getTotalBudget() == null ? Long.MAX_VALUE : refundTeam.getTotalBudget();
            long remaining = refundTeam.getRemainingBudget() == null ? 0L : refundTeam.getRemainingBudget();
            long spent = refundTeam.getSpent() == null ? 0L : refundTeam.getSpent();
            refundTeam.setRemainingBudget(Math.min(totalBudget, remaining + refundAmount));
            refundTeam.setSpent(Math.max(0L, spent - refundAmount));
            teamRepo.save(refundTeam);
        } else if (player.getStatus() == SportsAuctionPlayer.PlayerStatus.SELLING) {
            SportsAuctionBid topBid = bidRepo.findTopBidsForPlayer(player.getId(), PageRequest.of(0, 1))
                    .stream().findFirst().orElse(null);
            if (topBid != null && topBid.getTeam() != null) {
                refundTeam = teamRepo.findByIdForUpdate(topBid.getTeam().getId())
                        .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", topBid.getTeam().getId()));
                long reserved = refundTeam.getReservedBudget() == null ? 0L : refundTeam.getReservedBudget();
                refundAmount = topBid.getBidAmount() == null ? 0L : topBid.getBidAmount();
                refundTeam.setReservedBudget(Math.max(0L, reserved - refundAmount));
                teamRepo.save(refundTeam);
            }
        }

        String previousStatus = player.getStatus().name();
        player.setStatus(SportsAuctionPlayer.PlayerStatus.WITHDRAWN);
        player.setAssignedTeam(null);
        player.setSoldPrice(null);
        player.setRtmUsed(false);
        player.setSoldAt(null);
        SportsAuctionPlayer saved = playerRepo.save(player);
        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config).action("PLAYER_WITHDRAWN").player(player)
                .team(refundTeam).amount(refundAmount)
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes("" + player.getPlayerName() + " withdrawn from " + previousStatus
                        + (refundAmount > 0 ? "; refunded ₹" + refundAmount + " to " + refundTeam.getTeamName() : ""))
                .build());

        invalidateAuctionCaches(config.getId());
        auctionWs.broadcastPlayerWithdrawn(config.getId(),
                new SportsAuctionWebSocketService.PlayerWithdrawnPayload(player.getId(), player.getPlayerName(),
                        refundTeam != null ? refundTeam.getId() : null,
                        refundTeam != null ? refundTeam.getTeamName() : null, refundAmount, wasSold));
        return saved;
    }

    @Override
    @Transactional
    public java.util.Map<String, Object> resetAuction(Long configId, Long adminUserId) {
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() == SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new AuctionStateException("Pause the auction before resetting it");
        }

        int addedCount = addMissingConfirmedRegistrations(config);
        List<SportsAuctionPlayer> players = playerRepo.findAllByConfigIdForUpdate(configId);
        // A squad's size limit is derived from totalPlayers, so it must cover the whole pool.
        if (config.getTotalPlayers() == null || config.getTotalPlayers() < players.size()) {
            config.setTotalPlayers(players.size());
        }
        int bidCount = bidRepo.deleteByConfigId(configId);
        int order = 0;
        for (SportsAuctionPlayer player : players) {
            player.setStatus(SportsAuctionPlayer.PlayerStatus.QUEUED);
            player.setQueueOrder(++order);
            player.setAssignedTeam(null);
            player.setSoldPrice(null);
            player.setRtmUsed(false);
            player.setSoldAt(null);
        }
        playerRepo.saveAll(players);
        withdrawCaptainPlayers(config);

        List<SportsAuctionTeam> configuredTeams = teamRepo.findByConfigIdOrderByTeamName(configId);
        for (SportsAuctionTeam configuredTeam : configuredTeams) {
            SportsAuctionTeam team = teamRepo.findByIdForUpdate(configuredTeam.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", configuredTeam.getId()));
            team.setRemainingBudget(team.getTotalBudget() == null ? 0L : team.getTotalBudget());
            team.setReservedBudget(0L);
            team.setSpent(0L);
            team.setRtmCardsRemaining(2);
            teamRepo.save(team);
        }

        String previousStatus = config.getStatus().name();
        config.setStatus(SportsAuctionConfig.AuctionStatus.DRAFT);
        configRepo.save(config);
        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config).action("AUCTION_RESET")
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes("Reset for testing: " + players.size() + " players (" + addedCount
                        + " added from registrations), " + bidCount
                        + " bids cleared, " + configuredTeams.size() + " team budgets restored; status "
                        + previousStatus + " → DRAFT")
                .build());
        invalidateAuctionCaches(configId);
        auctionWs.broadcastStatusChange(configId, previousStatus, "DRAFT");
        auctionWs.broadcastAuctionReset(configId,
                new SportsAuctionWebSocketService.AuctionResetPayload(configId, "DRAFT",
                        players.size(), bidCount, configuredTeams.size()));
        return java.util.Map.of("configId", configId, "status", "DRAFT",
                "playersReset", players.size(), "bidsCleared", bidCount,
                "teamsReset", configuredTeams.size(), "playersAdded", addedCount);
    }

    /** Backfills confirmed event registrations not yet in the pool and expands totalPlayers if needed. */
    private void syncMissingRegistrationsAndEnsureTotalPlayers(SportsAuctionConfig config) {
        if (config.getEvent() == null) {
            return;
        }
        int added = addMissingConfirmedRegistrations(config);
        if (added > 0) {
            long poolSize = Math.max(playerRepo.countByConfigId(config.getId()), added);
            if (config.getTotalPlayers() == null || config.getTotalPlayers() < poolSize) {
                config.setTotalPlayers((int) poolSize);
                configRepo.save(config);
            }
        }
    }

    /** Registrations confirmed before the auction config existed never reached its player pool. */
    private int addMissingConfirmedRegistrations(SportsAuctionConfig config) {
        return AuctionPlayerDefaults.syncMissingConfirmedRegistrations(
                config, registrationRepo, playerRepo, auctionConfigCategoryRepo, teamRepo);
    }

    /**
     * Captains lead their teams, so they are not auctioned. Withdraws the queued or unsold entry of
     * anyone who registered as "Captain" or who owns or captains a team. Safe to repeat; it also
     * fixes pools built before the team existed.
     */
    private int withdrawCaptainPlayers(SportsAuctionConfig config) {
        List<SportsAuctionTeam> teams = teamRepo.findByConfigIdOrderByTeamName(config.getId());
        Set<String> captainRegKeys = captainRegistrationKeysFor(config);
        List<SportsAuctionPlayer> captains = playerRepo.findByConfigId(config.getId()).stream()
                .filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.QUEUED
                        || p.getStatus() == SportsAuctionPlayer.PlayerStatus.PASSED)
                .filter(p -> AuctionCaptains.isCaptainEntry(p, teams, captainRegKeys))
                .toList();
        if (captains.isEmpty()) return 0;
        captains.forEach(p -> p.setStatus(SportsAuctionPlayer.PlayerStatus.WITHDRAWN));
        playerRepo.saveAll(captains);
        invalidateAuctionCaches(config.getId());
        log.info("Kept {} captain(s) out of auction {}", captains.size(), config.getId());
        return captains.size();
    }

    private Set<String> captainRegistrationKeysFor(SportsAuctionConfig config) {
        if (config == null || config.getEvent() == null || config.getEvent().getId() == null) {
            return Set.of();
        }
        return AuctionCaptains.captainRegistrationKeys(
                registrationRepo.findByEventIdAndStatus(
                        config.getEvent().getId(), SportsEventRegistration.RegistrationStatus.CONFIRMED));
    }

    private void invalidateAuctionCaches(Long configId) {
        if (auctionCacheService != null) auctionCacheService.invalidate(configId);
        if (analyticsCacheService != null) analyticsCacheService.invalidateAll();
        if (dashboardCacheService != null) dashboardCacheService.invalidateAll();
    }

    @Override
    @Transactional
    public int requeueUnsoldPlayers(Long configId, Long adminUserId) {
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        if (config.getStatus() == SportsAuctionConfig.AuctionStatus.COMPLETED
                || config.getStatus() == SportsAuctionConfig.AuctionStatus.CANCELLED) {
            throw new AuctionStateException("Cannot re-queue players for a " + config.getStatus() + " auction");
        }
        if (config.getUnsoldRule() == SportsAuctionConfig.UnsoldRule.RESERVE_POOL) {
            throw new AuctionStateException(
                    "Players under RESERVE_POOL stay in the standby reserve pool and must be allocated via reserve replacement.");
        }
        List<SportsAuctionPlayer> passed = playerRepo.findByConfigIdAndStatusOrderByQueueOrderAsc(
                configId, SportsAuctionPlayer.PlayerStatus.PASSED);
        if (passed.isEmpty()) {
            return 0;
        }
        int maxOrder = playerRepo.findQueuedByConfig(configId)
                .stream().mapToInt(SportsAuctionPlayer::getQueueOrder).max().orElse(0);
        boolean discountBase = config.getUnsoldRule() == SportsAuctionConfig.UnsoldRule.RE_AUCTION_BASE;
        for (SportsAuctionPlayer p : passed) {
            if (discountBase) {
                int currentBase = p.getBasePrice() != null ? p.getBasePrice() : config.getBasePrice();
                p.setBasePrice(Math.max(100, currentBase / 2));
            }
            p.setQueueOrder(++maxOrder);
            p.setStatus(SportsAuctionPlayer.PlayerStatus.QUEUED);
            playerRepo.save(p);
        }
        if (auctionCacheService != null) {
            auctionCacheService.invalidate(configId);
        }
        logRepo.save(SportsAuctionSessionLog.builder()
                .config(config)
                .action("REQUEUE_UNSOLD")
                .performedBy(userRepo.getReferenceById(adminUserId))
                .notes("Re-queued " + passed.size() + " unsold player(s) under rule " + config.getUnsoldRule())
                .build());
        return passed.size();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionPlayerResponse> getReservePool(Long configId) {
        return getPlayerResponses(configId, null, SportsAuctionPlayer.PlayerStatus.PASSED.name());
    }

    @Override
    @Transactional(readOnly = true)
    public SportsAuctionStatsResponse getAuctionStats(Long configId) {
        if (auctionCacheService != null) {
            return auctionCacheService.getAuctionStats(configId, () -> loadAuctionStatsFromDb(configId));
        }
        return loadAuctionStatsFromDb(configId);
    }

    private SportsAuctionStatsResponse loadAuctionStatsFromDb(Long configId) {
        SportsAuctionConfig config = configRepo.findById(configId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", configId));

        // Captains lead their teams and are not auctioned, and only teams with a confirmed captain take
        // part: the counts leave out both, as the auction screens do.
        List<SportsAuctionTeam> allTeams = teamRepo.findByConfigIdOrderByTeamName(configId);
        Set<String> captainRegKeys = captainRegistrationKeysFor(config);
        List<SportsAuctionPlayer> pool = playerRepo.findByConfigId(configId);
        List<SportsAuctionPlayer> auctionable = pool.stream()
                .filter(p -> p.getStatus() != SportsAuctionPlayer.PlayerStatus.WITHDRAWN)
                .filter(p -> !AuctionCaptains.isCaptainEntry(p, allTeams, captainRegKeys))
                .toList();

        long totalPlayers = auctionable.size();
        if (pool.isEmpty()) {
            if (config.getEvent() != null) {
                totalPlayers = registrationRepo.findByEventIdAndStatus(
                                config.getEvent().getId(),
                                com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED)
                        .stream()
                        .filter(r -> !AuctionCaptains.isCaptainRegistration(r))
                        .filter(r -> !AuctionCaptains.isCaptainEntry(r.getUser(),
                                r.getPlayerName() != null && !r.getPlayerName().isBlank() ? r.getPlayerName()
                                        : (r.getUser() != null ? r.getUser().getFullName() : null), allTeams))
                        .count();
            } else {
                Long communityId = resolveConfigCommunityId(config);
                Long sportId = config.getSport().getId();
                if (communityId != null) {
                    totalPlayers = registrationRepo.countActiveRegistrationsForCommunityAndSport(communityId, sportId);
                }
            }
        }

        long soldPlayers = pool.stream()
                .filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.SOLD
                        || p.getStatus() == SportsAuctionPlayer.PlayerStatus.RETAINED)
                .count();
        long queuedPlayers = auctionable.stream().filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.QUEUED).count();
        long passedPlayers = auctionable.stream().filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.PASSED).count();
        long sellingPlayers = auctionable.stream().filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.SELLING).count();
        long withdrawnPlayers = pool.stream().filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.WITHDRAWN).count();

        List<SportsAuctionTeam> playing = allTeams.stream().filter(AuctionCaptains::takesPartInAuction).toList();
        long totalTeams = playing.size();
        long totalBudget = playing.stream().mapToLong(t -> t.getTotalBudget() != null ? t.getTotalBudget() : 0L).sum();
        long totalSpent = playing.stream().mapToLong(t -> t.getSpent() != null ? t.getSpent() : 0L).sum();

        int effectiveTeams = resolveEffectiveTotalTeams(config, allTeams);
        int effectivePlayers = Math.max(resolveEffectiveTotalPlayers(config), (int) totalPlayers);
        int maxSquadSize = (int) SquadLimitRule.maxSquadSize(effectiveTeams, effectivePlayers);
        int squadLimit = config.getSquadLimit() != null ? config.getSquadLimit() : 0;
        int basePrice = config.getBasePrice() != null ? config.getBasePrice() : 0;
        long remainingBudget = Math.max(0L, totalBudget - totalSpent);

        return new SportsAuctionStatsResponse(
                totalPlayers, soldPlayers, queuedPlayers, totalTeams, totalBudget, totalSpent,
                passedPlayers, sellingPlayers, withdrawnPlayers, maxSquadSize, squadLimit, basePrice, remainingBudget);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionTeamResponse> getTeamResponses(Long configId, boolean participatingOnly) {
        SportsAuctionConfig config = configRepo.findById(configId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", configId));
        List<SportsAuctionTeam> teams = teamRepo.findByConfigIdWithPlayers(configId);
        List<SportsAuctionTeam> allTeams = teams.isEmpty() ? teamRepo.findByConfigIdOrderByTeamName(configId) : teams;
        int effectiveTeams = resolveEffectiveTotalTeams(config, allTeams);
        int effectivePlayers = resolveEffectiveTotalPlayers(config);
        int maxSquadSize = (int) SquadLimitRule.maxSquadSize(effectiveTeams, effectivePlayers);
        int squadLimit = config.getSquadLimit() != null ? config.getSquadLimit() : 0;
        int minBasePrice = resolveMinBasePrice(config, playerRepo.findSellingPlayer(configId).orElse(null));
        int reserveBase = config.getBasePrice() != null && config.getBasePrice() > 0
                ? config.getBasePrice() : minBasePrice;

        List<SportsAuctionPlayer.PlayerStatus> owned =
                List.of(SportsAuctionPlayer.PlayerStatus.SOLD, SportsAuctionPlayer.PlayerStatus.RETAINED);
        Map<Long, Long> acquiredByTeam = new HashMap<>();
        for (SportsAuctionTeam t : allTeams) {
            long count = t.getPlayers() != null
                    ? t.getPlayers().stream().filter(p -> p.getStatus() != null && owned.contains(p.getStatus())).count()
                    : playerRepo.countByAssignedTeamIdAndStatusIn(t.getId(), owned);
            acquiredByTeam.put(t.getId(), count);
        }

        return teams.stream()
                .filter(t -> !participatingOnly || AuctionCaptains.takesPartInAuction(t))
                .map(t -> buildTeamResponse(t, config, maxSquadSize, squadLimit, minBasePrice, reserveBase, allTeams, acquiredByTeam))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SportsAuctionTeamResponse toTeamResponse(SportsAuctionTeam team) {
        if (team == null) return null;
        SportsAuctionConfig config = team.getConfig();
        if (config == null) {
            return buildTeamResponse(team, null, 0, 0, 0, 0, List.of(team), Map.of());
        }
        List<SportsAuctionTeam> allTeams = teamRepo.findByConfigIdOrderByTeamName(config.getId());
        int maxSquadSize = (int) SquadLimitRule.maxSquadSize(
                resolveEffectiveTotalTeams(config, allTeams),
                resolveEffectiveTotalPlayers(config));
        int squadLimit = config.getSquadLimit() != null ? config.getSquadLimit() : 0;
        int minBasePrice = resolveMinBasePrice(config, null);
        int reserveBase = config.getBasePrice() != null && config.getBasePrice() > 0
                ? config.getBasePrice() : minBasePrice;
        List<SportsAuctionPlayer.PlayerStatus> owned =
                List.of(SportsAuctionPlayer.PlayerStatus.SOLD, SportsAuctionPlayer.PlayerStatus.RETAINED);
        Map<Long, Long> acquiredByTeam = new HashMap<>();
        for (SportsAuctionTeam other : allTeams) {
            acquiredByTeam.put(other.getId(), playerRepo.countByAssignedTeamIdAndStatusIn(other.getId(), owned));
        }
        return buildTeamResponse(team, config, maxSquadSize, squadLimit, minBasePrice, reserveBase, allTeams, acquiredByTeam);
    }

    private SportsAuctionTeamResponse buildTeamResponse(
            SportsAuctionTeam t,
            SportsAuctionConfig config,
            int maxSquadSize,
            int squadLimit,
            int minBasePrice,
            int reserveBase,
            List<SportsAuctionTeam> allTeams,
            Map<Long, Long> acquiredByTeam) {
        List<SportsAuctionPlayer.PlayerStatus> owned =
                List.of(SportsAuctionPlayer.PlayerStatus.SOLD, SportsAuctionPlayer.PlayerStatus.RETAINED);
        long acquired = acquiredByTeam.containsKey(t.getId())
                ? acquiredByTeam.get(t.getId())
                : (t.getPlayers() != null
                    ? t.getPlayers().stream().filter(p -> p.getStatus() != null && owned.contains(p.getStatus())).count()
                    : 0L);

        long reservedForMinSquad = SquadLimitRule.mandatoryReserveForRemainingSlots(squadLimit, acquired, reserveBase);
        long available = t.getAvailableBudget();
        long maxBidAllowed = SquadLimitRule.maxBidAllowed(available, squadLimit, acquired, maxSquadSize, reserveBase);
        int playersNeeded = squadLimit > 0 ? (int) Math.max(0L, squadLimit - acquired) : 0;
        int slotsRemaining = maxSquadSize > 0 ? (int) Math.max(0L, maxSquadSize - acquired) : 0;

        boolean waitingOnSquadLimit = false;
        if (config != null && SquadLimitRule.isActive(squadLimit) && acquired >= squadLimit) {
            List<Long> otherEligibleCounts = allTeams.stream()
                    .filter(other -> !other.getId().equals(t.getId()) && AuctionCaptains.takesPartInAuction(other))
                    .filter(other -> {
                        long oc = acquiredByTeam.getOrDefault(other.getId(), 0L);
                        long oRem = other.getRemainingBudget() != null ? other.getRemainingBudget() : 0L;
                        return (maxSquadSize <= 0 || oc < maxSquadSize) && (minBasePrice <= 0 || oRem >= minBasePrice);
                    })
                    .map(other -> acquiredByTeam.getOrDefault(other.getId(), 0L))
                    .toList();
            waitingOnSquadLimit = SquadLimitRule.mustWait(squadLimit, acquired, otherEligibleCounts);
        }
        boolean squadFull = maxSquadSize > 0 && acquired >= maxSquadSize;
        boolean canBid = !squadFull && !waitingOnSquadLimit && (minBasePrice <= 0 || maxBidAllowed >= minBasePrice);
        if (waitingOnSquadLimit) {
            maxBidAllowed = 0L;
        }

        List<SportsAuctionTeamPlayerResponse> playerDtos = t.getPlayers() == null ? List.of() : t.getPlayers().stream()
                .filter(player -> player.getStatus() != SportsAuctionPlayer.PlayerStatus.WITHDRAWN)
                .map(player -> new SportsAuctionTeamPlayerResponse(
                        player.getId(), player.getPlayerName(), player.getPlayerName(),
                        player.getPlayerRole(), player.getPlayerRole(), player.getCategory(),
                        player.getSoldPrice(), player.getStatus() != null ? player.getStatus().name() : null))
                .toList();

        return SportsAuctionTeamResponse.builder()
                .id(t.getId())
                .configId(t.getConfig() != null ? t.getConfig().getId() : null)
                .eventId(t.getEventId())
                .teamName(t.getTeamName())
                .ownerName(t.getOwnerName())
                .ownerUserId(t.getOwnerUser() != null ? t.getOwnerUser().getId() : null)
                .captainUserId(t.getCaptainUser() != null ? t.getCaptainUser().getId() : null)
                .colorHex(t.getColorHex())
                .logoUrl(t.getLogoUrl())
                .emoji(t.getLogoEmoji())
                .totalBudget(t.getTotalBudget())
                .remainingBudget(t.getRemainingBudget())
                .reservedBudget(t.getReservedBudget())
                .availableBudget(available)
                .spent(t.getSpent())
                .rtmCardsRemaining(t.getRtmCardsRemaining())
                .captainNomination(t.getCaptainNomination())
                .captainConfirmation(t.getCaptainConfirmation())
                .createdAt(t.getCreatedAt())
                .players(playerDtos)
                .acquiredPlayers(acquired)
                .maxSquadSize(maxSquadSize)
                .squadLimit(squadLimit)
                .playersNeeded(playersNeeded)
                .slotsRemaining(slotsRemaining)
                .reservedForMinSquad(reservedForMinSquad)
                .maxBidAllowed(maxBidAllowed)
                .canBid(canBid)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public long getConfirmedRegistrationCount(Long configId) {
        SportsAuctionConfig config = configRepo.findById(configId)
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("SportsAuctionConfig", configId));

        if (config.getEvent() != null) {
            return registrationRepo.countByEventIdAndStatus(config.getEvent().getId(), com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED);
        }

        // Fallback
        Long communityId = config.getCreatedBy() != null && config.getCreatedBy().getCommunity() != null 
                ? config.getCreatedBy().getCommunity().getId() : null;
        Long sportId = config.getSport().getId();
        if (communityId != null) {
            return registrationRepo.countActiveRegistrationsForCommunityAndSport(
                    communityId, sportId);
        }
        return 0;
    }

    // ── GET BID HISTORY ───────────────────────────────────────────
    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionBid> getBidHistory(Long playerId) {
        return bidRepo.findByPlayerIdOrderByBidAtDesc(playerId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionPlayer> getPlayers(Long configId, String category, String status) {
        if (category != null) {
            return playerRepo.findByConfigIdAndCategoryOrderByQueueOrder(configId, category);
        }
        if (status != null) {
             return playerRepo.findByConfigIdAndStatusOrderByQueueOrderAsc(configId, SportsAuctionPlayer.PlayerStatus.valueOf(status));
        }
        return playerRepo.findByConfigId(configId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionPlayerResponse> getPlayerResponses(Long configId, String category, String status) {
        List<SportsAuctionPlayer> players = getPlayers(configId, category, status);
        if (players.isEmpty()) {
            return List.of();
        }
        Map<Long, List<com.manacommunity.api.user.model.FamilyMember>> familyByUserId = Map.of();
        if (familyMemberRepository != null) {
            Set<Long> userIds = players.stream()
                    .map(SportsAuctionPlayer::getUser)
                    .filter(java.util.Objects::nonNull)
                    .map(AppUser::getId)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toSet());
            if (!userIds.isEmpty()) {
                familyByUserId = familyMemberRepository.findByUserIdIn(userIds).stream()
                        .filter(fm -> fm.getUser() != null && fm.getUser().getId() != null)
                        .collect(Collectors.groupingBy(fm -> fm.getUser().getId()));
            }
        }
        final Map<Long, List<com.manacommunity.api.user.model.FamilyMember>> lookup = familyByUserId;
        return players.stream()
                .map(p -> {
                    AppUser u = p.getUser();
                    List<com.manacommunity.api.user.model.FamilyMember> members =
                            (u != null && u.getId() != null) ? lookup.getOrDefault(u.getId(), List.of()) : List.of();
                    String photo = com.manacommunity.api.sports.util.AuctionPlayerPhoto.urlFor(u, members, p.getPlayerName());
                    return com.manacommunity.api.sports.controller.SportsAuctionPlayerController.toResponse(p, photo);
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SportsAuctionPlayerResponse toPlayerResponse(SportsAuctionPlayer player) {
        if (player == null) return null;
        SportsAuctionPlayer managed = player.getId() != null
                ? playerRepo.findById(player.getId()).orElse(player)
                : player;
        return com.manacommunity.api.sports.controller.SportsAuctionPlayerController.toResponse(
                managed, resolveProfilePicUrl(managed));
    }

    @Override
    @Transactional
    public SportsAuctionPlayer createPlayer(Long configId, SportsAuctionPlayerRequest req) {
        SportsAuctionConfig config = configRepo.findById(configId)
            .orElseThrow(() -> new IllegalArgumentException("Invalid auction config ID"));

        // Compile stats JSON string manually or using a library.
        // For simplicity, constructing a JSON string from the DTO properties.
        StringBuilder statsJson = new StringBuilder("{");
        if (req.getMatches() != null) statsJson.append("\"matches\":").append(req.getMatches()).append(",");
        if (req.getRuns() != null) statsJson.append("\"runs\":").append(req.getRuns()).append(",");
        if (req.getWickets() != null) statsJson.append("\"wickets\":").append(req.getWickets()).append(",");
        if (req.getStrikeRate() != null) statsJson.append("\"strikeRate\":").append(req.getStrikeRate()).append(",");
        if (req.getEconomy() != null) statsJson.append("\"economy\":").append(req.getEconomy()).append(",");
        if (req.getAvgScore() != null) statsJson.append("\"avgScore\":").append(req.getAvgScore()).append(",");
        if (req.getNotes() != null && !req.getNotes().isBlank()) {
            statsJson.append("\"notes\":\"").append(escapeJson(req.getNotes())).append("\",");
        }

        String finalStats = "{}";
        if (statsJson.length() > 1) {
            statsJson.deleteCharAt(statsJson.length() - 1); // remove trailing comma
            statsJson.append("}");
            finalStats = statsJson.toString();
        }

        // Get max queue order for the config to append this player
        int maxOrder = playerRepo.findByConfigIdAndCategoryOrderByQueueOrder(configId, req.getCategory())
                                 .stream().mapToInt(SportsAuctionPlayer::getQueueOrder).max().orElse(0);

        AppUser linkedUser = req.getUserId() != null ? userRepo.findById(req.getUserId()).orElse(null) : null;

        SportsAuctionPlayer player = SportsAuctionPlayer.builder()
            .config(config)
            .community(config.getCommunity() != null ? config.getCommunity() : (config.getEvent() != null ? config.getEvent().getCommunity() : null))
            .user(linkedUser)
            .playerName(req.getPlayerName())
            .category(req.getCategory())
            .playerRole(req.getPlayerRole())
            .age(req.getAge())
            .basePrice(req.getBasePrice())
            .innings(req.getInnings())
            .bestBowling(req.getBestBowling())
            .cricheroesUrl(req.getCricHeroesUrl())
            .queueOrder(maxOrder + 1)
            .status(SportsAuctionPlayer.PlayerStatus.QUEUED)
            .statsJson(finalStats)
            .build();

        SportsAuctionPlayer saved = playerRepo.save(player);
        int effectivePlayers = resolveEffectiveTotalPlayers(config);
        if (config.getTotalPlayers() == null || config.getTotalPlayers() < effectivePlayers) {
            config.setTotalPlayers(effectivePlayers);
            configRepo.save(config);
        }
        return saved;
    }

    @Override
    @Transactional
    public void deletePlayer(Long playerId) {
        SportsAuctionPlayer player = playerRepo.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionPlayer", playerId));
        if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.QUEUED) {
            throw new AuctionStateException(
                    "Cannot delete " + player.getPlayerName() + ": only players still queued (not yet sold, "
                            + "selling or withdrawn) can be removed from the pool. Withdraw it first instead.");
        }
        playerRepo.delete(player);
    }

    private static String escapeJson(String raw) {
        return raw.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private void notifyAuctionTeamOwners(SportsAuctionConfig config, NotificationType type,
                                           String title, String body, NotificationPriority priority) {
        try {
            List<Long> ownerIds = teamRepo.findByConfigIdOrderByTeamName(config.getId()).stream()
                    .filter(t -> t.getOwnerUser() != null && t.getOwnerUser().getId() != null)
                    .map(t -> t.getOwnerUser().getId())
                    .distinct()
                    .toList();
            if (!ownerIds.isEmpty()) {
                notificationService.createBulkNotifications(
                        ownerIds, type, NotificationCategory.AUCTION,
                        title, body, null,
                        ReferenceType.AUCTION_CONFIG, config.getId(),
                        priority, null, null);
            }
        } catch (Exception e) {
            log.warn("Failed to persist {} notifications for auction {}", type, config.getId(), e);
        }
    }

    // ── PICK RANDOM PLAYER FOR LIVE AUCTION ──────────────────────
    @Override
    @Transactional
    public PlayerWithBidResponse pickRandomPlayer(Long configId) {
        // Lock the config row to serialize all pick operations for this auction
        SportsAuctionConfig config = configRepo.findByIdForUpdate(configId)
            .orElseThrow(() -> new IllegalArgumentException("Auction config not found: " + configId));

        // Start the auction automatically if it's currently ACTIVE
        if (config.getStatus() == SportsAuctionConfig.AuctionStatus.ACTIVE) {
            long teamCount = teamRepo.countByConfigId(configId);
            if (teamCount < 2) {
                throw new AuctionStateException("Cannot start auction: At least 2 teams must be configured.");
            }
            config.setStatus(SportsAuctionConfig.AuctionStatus.LIVE);
            config = configRepo.save(config);
            if (auctionCacheService != null) {
                auctionCacheService.invalidate(configId);
            }
            auctionWs.broadcastStatusChange(configId, "ACTIVE", "LIVE");
            auditService.record(
                com.manacommunity.api.security.AuditAction.AUCTION_STARTED,
                com.manacommunity.api.security.AuditModule.AUCTION,
                "SportsAuctionConfig", String.valueOf(configId),
                "ACTIVE", "LIVE");
        } else if (config.getStatus() != SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new AuctionStateException("Cannot pick next player when auction is " + config.getStatus());
        }

        // Check if there's already a SELLING player — return them first
        var sellingOpt = playerRepo.findSellingPlayer(configId);
        if (sellingOpt.isPresent()) {
            SportsAuctionPlayer selling = sellingOpt.get();
            java.util.Optional<Long> maxBidOpt = bidRepo.findMaxBidForPlayer(selling.getId());
            int effectiveBase = (selling.getBasePrice() != null && selling.getBasePrice() > 0)
                    ? selling.getBasePrice()
                    : config.getBasePrice();
            long currentBid = maxBidOpt.orElse(0L);
            String currentBidTeam = maxBidOpt.isPresent()
                ? bidRepo.findTopBidsForPlayer(selling.getId(),
                        org.springframework.data.domain.PageRequest.of(0, 1))
                    .stream().findFirst()
                    .map(b -> b.getTeam().getTeamName())
                    .orElse(null)
                : null;
            int nextIncrement = maxBidOpt.isPresent()
                    ? config.calculateNextIncrement(currentBid)
                    : effectiveBase;
            long nextBid = maxBidOpt.isPresent()
                    ? (currentBid + nextIncrement)
                    : effectiveBase;
            return new PlayerWithBidResponse(
                selling.getId(), selling.getPlayerName(), selling.getCategory(),
                selling.getPlayerRole(), selling.getAge(), selling.getBasePrice(),
                selling.getStatsJson(), currentBid, nextBid,
                nextIncrement, currentBidTeam, selling.getQueueOrder(),
                selling.getStatus().name(),
                selling.getInnings(), selling.getBestBowling(),
                selling.getCricheroesId(), selling.getCricheroesUrl(), selling.getVerifiedAt(),
                resolveProfilePicUrl(selling),
            com.manacommunity.api.sports.util.AuctionPlayerFlat.labelFor(selling.getUser())
            );
        }

        withdrawCaptainPlayers(config);

        // Pick a random QUEUED player, holding back passed ones until the others have had a turn
        List<SportsAuctionPlayer> queued = playerRepo.findQueuedByConfig(configId);
        if (queued.isEmpty()) {
            throw new AuctionStateException("No more players in queue. Auction pool is empty.");
        }

        List<SportsAuctionPlayer> candidates = com.manacommunity.api.sports.util.AuctionPickPool.candidates(
                queued, logRepo.findByConfigIdOrderByIdDesc(configId));
        SportsAuctionPlayer picked = candidates.get(new java.util.Random().nextInt(candidates.size()));

        // Lock the chosen player row before mutating status
        picked = playerRepo.findByIdForUpdate(picked.getId())
            .orElseThrow(() -> new IllegalStateException("Player disappeared during pick"));
        if (picked.getStatus() != SportsAuctionPlayer.PlayerStatus.QUEUED) {
            throw new AuctionStateException("Player " + picked.getPlayerName() + " is no longer QUEUED");
        }

        picked.setStatus(SportsAuctionPlayer.PlayerStatus.SELLING);
        playerRepo.save(picked);

        log.info("Random player picked for auction: {} (id={})", picked.getPlayerName(), picked.getId());

        int pickedEffectiveBase = (picked.getBasePrice() != null && picked.getBasePrice() > 0)
                ? picked.getBasePrice()
                : config.getBasePrice();
        PlayerWithBidResponse response = new PlayerWithBidResponse(
            picked.getId(), picked.getPlayerName(), picked.getCategory(),
            picked.getPlayerRole(), picked.getAge(), picked.getBasePrice(),
            picked.getStatsJson(), 0L,
            (long) pickedEffectiveBase,
            pickedEffectiveBase,
            null, picked.getQueueOrder(), picked.getStatus().name(),
            picked.getInnings(), picked.getBestBowling(),
            picked.getCricheroesId(), picked.getCricheroesUrl(), picked.getVerifiedAt(),
            resolveProfilePicUrl(picked),
            com.manacommunity.api.sports.util.AuctionPlayerFlat.labelFor(picked.getUser())
        );

        if (auctionCacheService != null) {
            auctionCacheService.setCurrentPlayer(configId, response);
        }

        auctionWs.broadcastPlayerPicked(configId, response);

        return response;
    }
}
