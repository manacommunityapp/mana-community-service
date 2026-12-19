package com.manacommunity.api.sports.service.impl;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionTeam;


import com.manacommunity.api.security.AuditAction;

import com.manacommunity.api.security.AuditModule;

import com.manacommunity.api.security.AuditService;

import com.manacommunity.api.sports.dto.SportsAuctionTeamRequest;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.*;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.service.SportsAuctionTeamService;
import com.manacommunity.api.service.NotificationManagementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsAuctionTeamServiceImpl implements SportsAuctionTeamService {

    private final SportsAuctionTeamRepository teamRepo;
    private final SportsAuctionConfigRepository configRepo;
    private final AppUserRepository userRepo;
    private final com.manacommunity.api.security.AuditService auditService;
    private final NotificationManagementService notificationService;
    private final com.manacommunity.api.sports.repository.SportsEventRepository eventRepo;
    private final com.manacommunity.api.sports.repository.SportsAuctionConfigCategoryRepository auctionConfigCategoryRepo;
    private final com.manacommunity.api.sports.repository.SportsEventRegistrationRepository registrationRepo;
    private final com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository playerRepo;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsAuctionCacheService auctionCacheService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.ChatService chatService;

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionTeam> getTeams(Long configId) {
        return teamRepo.findByConfigIdWithPlayers(configId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionTeam> getAllTeams(Long configId) {
        return teamRepo.findByConfigIdWithPlayers(configId);
    }

    @Override
    @Transactional(readOnly = true)
    public Long getTeamConfigId(Long teamId) {
        return teamRepo.findById(teamId)
                .map(team -> team.getConfig().getId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", teamId));
    }

    @Override
    @Transactional
    public SportsAuctionTeam withdrawCaptain(Long teamId) {
        SportsAuctionTeam team = teamForCaptainChange(teamId);
        if (team.getPlayers() != null && team.getPlayers().stream()
                .anyMatch(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.SOLD)) {
            throw new AuctionStateException(
                    "This team has already bought players. Assign a new captain instead of only withdrawing.");
        }
        String previous = team.getOwnerName();
        team.setOwnerUser(null);
        team.setCaptainUser(null);
        team.setOwnerName(null);
        team.setCaptainNomination(false);
        team.setCaptainConfirmation(false);
        SportsAuctionTeam saved = teamRepo.save(team);
        recordCaptainChange(saved, previous, "captain withdrawn");
        return saved;
    }

    @Override
    @Transactional
    public SportsAuctionTeam assignCaptain(Long teamId, Long userId) {
        SportsAuctionTeam team = teamForCaptainChange(teamId);
        AppUser captain = userRepo.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId));
        SportsAuctionConfig config = team.getConfig();
        requireNotCaptainElsewhere(config.getId(), userId, team.getId());
        withdrawOwnPlayerEntry(config, captain);

        String previous = team.getOwnerName();
        if (previous != null && (previous + "'s Team").equals(team.getTeamName())) {
            team.setTeamName(captain.getFullName() + "'s Team");
        }
        appoint(team, captain);
        SportsAuctionTeam saved = teamRepo.save(team);
        recordCaptainChange(saved, previous, "captain=" + saved.getOwnerName());
        notifyAppointed(saved, captain);
        return saved;
    }

    private SportsAuctionTeam teamForCaptainChange(Long teamId) {
        SportsAuctionTeam team = teamRepo.findByIdWithPlayers(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", teamId));
        var status = team.getConfig().getStatus();
        if (status == SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new AuctionStateException("Pause the auction before changing a captain");
        }
        if (status == SportsAuctionConfig.AuctionStatus.COMPLETED
                || status == SportsAuctionConfig.AuctionStatus.CANCELLED) {
            throw new AuctionStateException("Captains cannot be changed on a " + status + " auction");
        }
        if (team.getReservedBudget() != null && team.getReservedBudget() > 0) {
            throw new AuctionStateException("This team holds the leading bid. Finish the current player first.");
        }
        return team;
    }

    private void requireNotCaptainElsewhere(Long configId, Long userId, Long exceptTeamId) {
        teamRepo.findByConfigIdOrderByTeamName(configId).stream()
                .filter(other -> !other.getId().equals(exceptTeamId))
                .filter(com.manacommunity.api.sports.util.AuctionCaptains::takesPartInAuction)
                .filter(other -> com.manacommunity.api.sports.util.AuctionCaptains
                        .captainUserIds(List.of(other)).contains(userId))
                .findFirst()
                .ifPresent(other -> {
                    throw new com.manacommunity.api.exception.InvalidInputException(
                            "This person already captains " + other.getTeamName());
                });
    }

    /** A captain is not auctioned, so their own entry leaves the pool. Non-captain family members stay in it. */
    private void withdrawOwnPlayerEntry(SportsAuctionConfig config, AppUser captain) {
        if (config == null || config.getId() == null || captain == null || captain.getId() == null) return;
        List<SportsAuctionTeam> teams = teamRepo.findByConfigIdOrderByTeamName(config.getId());
        for (SportsAuctionPlayer player : playerRepo.findByConfigId(config.getId())) {
            boolean matches = com.manacommunity.api.sports.util.AuctionCaptains.isCaptainEntry(
                    player.getUser(), player.getPlayerName(), java.util.Set.of(captain.getId()))
                    || com.manacommunity.api.sports.util.AuctionCaptains.isCaptainEntry(
                    player.getUser(), player.getPlayerName(), teams);
            if (!matches) continue;
            if (player.getStatus() == SportsAuctionPlayer.PlayerStatus.SOLD
                    || player.getStatus() == SportsAuctionPlayer.PlayerStatus.SELLING) {
                throw new AuctionStateException(player.getPlayerName()
                        + " is already sold or on the block. Withdraw that player entry first.");
            }
            if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.WITHDRAWN) {
                player.setStatus(SportsAuctionPlayer.PlayerStatus.WITHDRAWN);
                playerRepo.save(player);
            }
        }
    }

    private static void appoint(SportsAuctionTeam team, AppUser captain) {
        team.setOwnerUser(captain);
        team.setCaptainUser(captain);
        team.setOwnerName(captain.getFullName());
        team.setCaptainNomination(true);
        team.setCaptainConfirmation(true);
    }

    private void recordCaptainChange(SportsAuctionTeam team, String previousCaptain, String change) {
        auditService.record(AuditAction.CAPTAIN_CONFIRMED, AuditModule.AUCTION,
                "SportsAuctionTeam", String.valueOf(team.getId()),
                "captain=" + previousCaptain, change);
        invalidateAuctionCache(team.getConfig().getId());
    }

    private static String sanitizeTeamLogoUrl(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.regionMatches(true, 0, "javascript:", 0, 11)
                || trimmed.regionMatches(true, 0, "data:image/svg", 0, 14)) {
            return null;
        }
        if (trimmed.regionMatches(true, 0, "https://", 0, 8)
                || trimmed.regionMatches(true, 0, "http://", 0, 7)
                || trimmed.regionMatches(true, 0, "s3://", 0, 5)
                || trimmed.startsWith("/")) {
            return trimmed.length() <= 4096 ? trimmed : null;
        }
        if (trimmed.regionMatches(true, 0, "data:image/", 0, 11) && trimmed.length() <= 250_000) {
            return trimmed;
        }
        return null;
    }

    @Override
    @Transactional
    public SportsAuctionTeam updateTeamBranding(Long teamId, String logoUrl, String logoEmoji, String colorHex, Long actorUserId, boolean isAdmin) {
        SportsAuctionTeam team = teamRepo.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", teamId));
        boolean isOwnerOrCaptain = actorUserId != null && (
                (team.getOwnerUser() != null && actorUserId.equals(team.getOwnerUser().getId()))
                        || (team.getCaptainUser() != null && actorUserId.equals(team.getCaptainUser().getId()))
        );
        if (!isAdmin && !isOwnerOrCaptain) {
            throw new org.springframework.security.access.AccessDeniedException("Only admins or the team owner/captain may update team branding");
        }
        if (logoUrl != null) {
            team.setLogoUrl(sanitizeTeamLogoUrl(logoUrl));
        }
        if (logoEmoji != null) {
            String trimmedEmoji = logoEmoji.trim();
            team.setLogoEmoji(trimmedEmoji.isEmpty() ? null : trimmedEmoji.substring(0, Math.min(trimmedEmoji.length(), 16)));
        }
        if (colorHex != null && !colorHex.isBlank()) {
            String trimmedColor = colorHex.trim();
            team.setColorHex(trimmedColor.substring(0, Math.min(trimmedColor.length(), 10)));
        }
        SportsAuctionTeam saved = teamRepo.save(team);
        if (team.getConfig() != null) {
            invalidateAuctionCache(team.getConfig().getId());
        }
        return saved;
    }

    private void invalidateAuctionCache(Long configId) {
        if (auctionCacheService != null) auctionCacheService.invalidate(configId);
    }

    private void notifyAppointed(SportsAuctionTeam team, AppUser captain) {
        try {
            notificationService.createNotification(
                    captain.getId(), NotificationType.CAPTAIN_CONFIRMED, NotificationCategory.AUCTION,
                    "Captain Confirmed — " + team.getTeamName(),
                    "You are the captain of " + team.getTeamName(),
                    null, ReferenceType.AUCTION_TEAM, team.getId(),
                    NotificationPriority.NORMAL, null, null);
        } catch (Exception e) {
            log.warn("Failed to persist captain-appointed notification", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionTeam> getNominatedCaptains(Long eventId) {
        return configRepo.findByEventId(eventId)
                .map(config -> teamRepo.findByConfigIdAndCaptainNominationTrue(config.getId()))
                .orElseGet(List::of);
    }

    @Override
    @Transactional
    public SportsAuctionTeam createTeam(SportsAuctionTeamRequest req, Long adminUserId) {
        SportsAuctionConfig config = configRepo.findById(req.configId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionConfig", req.configId()));

        // With no captain chosen the team stays empty, as after a withdrawal. Nobody stands in: an account saved
        // here would have its own player entry kept out of the auction.
        Long captainId = req.ownerUserId();
        AppUser teamOwner = captainId == null ? null
                : userRepo.findById(captainId).orElseThrow(() -> new ResourceNotFoundException("AppUser", captainId));
        SportsAuctionTeam team = SportsAuctionTeam.builder()
            .config(config)
            .community(config.getCommunity() != null ? config.getCommunity() : (config.getEvent() != null ? config.getEvent().getCommunity() : null))
            .event(config.getEvent())
            .teamName(req.teamName())
            .eventId(config.getEvent() != null ? config.getEvent().getId() : null)
            .colorHex(req.colorHex())
            .logoUrl(sanitizeTeamLogoUrl(req.logoUrl()))
            .logoEmoji(req.logoEmoji())
            .totalBudget(req.totalBudget())
            .remainingBudget(req.totalBudget())
            .spent(0L)
            .captainNomination(false)
            .captainConfirmation(false)
            .build();

        if (teamOwner != null) {
            requireNotCaptainElsewhere(config.getId(), teamOwner.getId(), null);
            withdrawOwnPlayerEntry(config, teamOwner);
            // Someone with an unconfirmed nomination keeps that team row instead of getting a second one.
            team = teamRepo.findByConfigIdAndOwnerUserId(config.getId(), teamOwner.getId())
                    .map(nominated -> {
                        nominated.setTeamName(req.teamName());
                        nominated.setColorHex(req.colorHex());
                        if (req.logoUrl() != null) {
                            nominated.setLogoUrl(sanitizeTeamLogoUrl(req.logoUrl()));
                        }
                        if (req.logoEmoji() != null) {
                            nominated.setLogoEmoji(req.logoEmoji());
                        }
                        nominated.setTotalBudget(req.totalBudget());
                        nominated.setRemainingBudget(req.totalBudget()
                                - (nominated.getSpent() != null ? nominated.getSpent() : 0L));
                        return nominated;
                    })
                    .orElse(team);
            appoint(team, teamOwner);
        }

        SportsAuctionTeam savedTeam = teamRepo.save(team);
        auditService.record(
            com.manacommunity.api.security.AuditAction.TEAM_CREATED,
            com.manacommunity.api.security.AuditModule.AUCTION,
            "SportsAuctionTeam", String.valueOf(savedTeam.getId()),
            null,
            "name=" + savedTeam.getTeamName() + ", budget=" + savedTeam.getTotalBudget());
        invalidateAuctionCache(config.getId());

        if (teamOwner != null) {
            try {
                notificationService.createNotification(
                        teamOwner.getId(), NotificationType.TEAM_CREATED, NotificationCategory.AUCTION,
                        "Team Created — " + savedTeam.getTeamName(),
                        "Budget: ₹" + savedTeam.getTotalBudget(),
                        null, ReferenceType.AUCTION_TEAM, savedTeam.getId(),
                        NotificationPriority.NORMAL, null, null);
            } catch (Exception e) {
                log.warn("Failed to persist team-created notification", e);
            }
        }

        if (chatService != null && savedTeam.getTeamName() != null && !savedTeam.getTeamName().isBlank()) {
            try {
                // The organiser still starts the squad chat when there is no captain yet.
                AppUser starter = teamOwner != null ? teamOwner
                        : adminUserId != null ? userRepo.findById(adminUserId).orElse(null) : null;
                java.util.List<Long> memberIds = java.util.stream.Stream
                        .of(teamOwner != null ? teamOwner.getId() : null, adminUserId)
                        .filter(java.util.Objects::nonNull)
                        .distinct()
                        .toList();
                chatService.ensureGroupForCommunity(
                        savedTeam.getCommunity(), starter, savedTeam.getTeamName(), memberIds);
            } catch (Exception e) {
                log.warn("Failed to create squad group chat for auction team {}", savedTeam.getId(), e);
            }
        }

        return savedTeam;
    }

    @Override
    @Transactional
    public SportsAuctionTeam confirmCaptain(Long teamId, boolean confirm, Long callerUserId, boolean isAdmin) {
        SportsAuctionTeam team = teamRepo.findByIdWithPlayers(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", teamId));

        if (!isAdmin) {
            boolean isOwner = team.getOwnerUser() != null && team.getOwnerUser().getId().equals(callerUserId);
            boolean isCaptain = team.getCaptainUser() != null && team.getCaptainUser().getId().equals(callerUserId);
            if (!isOwner && !isCaptain) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "You can only confirm captaincy for your own team");
            }
        }

        if (confirm && !Boolean.TRUE.equals(team.getCaptainNomination())) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "Cannot confirm captaincy before the nomination is submitted.");
        }

        team.setCaptainConfirmation(confirm);
        SportsAuctionTeam saved = teamRepo.save(team);
        if (confirm) {
            AuctionPlayerDefaults.withdrawTeamCaptainFromPool(saved.getConfig(), saved, playerRepo);
        }

        auditService.record(
            com.manacommunity.api.security.AuditAction.CAPTAIN_CONFIRMED,
            com.manacommunity.api.security.AuditModule.AUCTION,
            "SportsAuctionTeam", String.valueOf(saved.getId()),
            "confirmed=" + !confirm,
            "confirmed=" + confirm + ", team=" + saved.getTeamName());

        try {
            Long recipientId = saved.getCaptainUser() != null ? saved.getCaptainUser().getId()
                    : (saved.getOwnerUser() != null ? saved.getOwnerUser().getId() : null);
            if (recipientId != null && confirm) {
                notificationService.createNotification(
                        recipientId, NotificationType.CAPTAIN_CONFIRMED, NotificationCategory.AUCTION,
                        "Captain Confirmed — " + saved.getTeamName(),
                        "You are confirmed as captain",
                        null, ReferenceType.AUCTION_TEAM, saved.getId(),
                        NotificationPriority.NORMAL, null, null);
            }
        } catch (Exception e) {
            log.warn("Failed to persist captain-confirmed notification", e);
        }

        return saved;
    }

    @Override
    @Transactional
    public SportsAuctionTeam nominateCaptain(Long eventId, Long userId, boolean nominate, String teamName) {
        return nominateCaptain(eventId, userId, false, nominate, teamName);
    }

    @Override
    @Transactional
    public SportsAuctionTeam nominateCaptain(Long eventId, Long userId, boolean isAdmin, boolean nominate, String teamName) {
        AppUser user = userRepo.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));

        com.manacommunity.api.sports.model.SportsEvent event = eventRepo.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEvent", eventId));

        if (!isAdmin && nominate) {
            if (!Boolean.TRUE.equals(event.getCaptainNominationOpen())) {
                throw new com.manacommunity.api.exception.InvalidInputException("Captain nominations are currently closed for this event.");
            }
        }

        SportsAuctionConfig config = configRepo.findByEventId(eventId)
                .orElseGet(() -> {
                    log.info("Auto-provisioning default SportsAuctionConfig for event id={}", eventId);
                    String baseSeason = (event.getName() != null && !event.getName().isBlank())
                            ? event.getName().trim()
                            : ("Season " + event.getId());
                    Long sportId = event.getSport() != null ? event.getSport().getId() : 1L;
                    // Marked distinctly from a season name an admin would pick themselves, so this
                    // placeholder never collides with createConfig()'s existsBySportIdAndSeasonName
                    // check when the admin later does the real "Setup Auction" for this event.
                    String seasonName = baseSeason + " (Auto-created, pending setup)";
                    if (configRepo.existsBySportIdAndSeasonName(sportId, seasonName)) {
                        seasonName = seasonName + " #" + event.getId();
                    }

                    // Reflect the event's actual confirmed registrations instead of a guessed
                    // placeholder, so the dashboard doesn't show a made-up player count.
                    long confirmedCount = registrationRepo.countByEventIdAndStatus(event.getId(),
                            com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED);
                    int totalPlayers = confirmedCount > 0 ? (int) confirmedCount : 80;

                    SportsAuctionConfig newConfig = SportsAuctionConfig.builder()
                            .sport(event.getSport())
                            .event(event)
                            .community(event.getCommunity())
                            .seasonName(seasonName)
                            .auctionFormat(SportsAuctionConfig.AuctionFormat.OPEN_AUCTION)
                            .totalTeams(8)
                            .totalPlayers(totalPlayers)
                            .budgetPerTeam(100000L)
                            .basePrice(1000)
                            .bidIncrementDefault(500)
                            .bidIncrementThreshold(10000L)
                            .bidIncrementAbove(1000)
                            .bidTimerSeconds(60)
                            .rtmEnabled(false)
                            .unsoldRule(SportsAuctionConfig.UnsoldRule.ROTATION_AUCTION)
                            .status(SportsAuctionConfig.AuctionStatus.DRAFT)
                            .createdBy(user)
                            .build();

                    SportsAuctionConfig savedConfig = configRepo.save(newConfig);
                    String sportName = event.getSport() != null ? event.getSport().getName() : null;
                    defaultCategoriesForSport(sportName).forEach(cat ->
                            auctionConfigCategoryRepo.save(new com.manacommunity.api.sports.model.SportsAuctionConfigCategory(savedConfig, cat)));
                    AuctionPlayerDefaults.syncMissingConfirmedRegistrations(
                            savedConfig, registrationRepo, playerRepo, auctionConfigCategoryRepo, teamRepo);
                    return savedConfig;
                });

        SportsAuctionTeam team = teamRepo.findByConfigIdAndOwnerUserId(config.getId(), userId)
                .orElseGet(() -> SportsAuctionTeam.builder()
                        .config(config)
                        .community(config.getCommunity() != null ? config.getCommunity() : (config.getEvent() != null ? config.getEvent().getCommunity() : null))
                        .event(config.getEvent())
                        .ownerUser(user)
                        .captainUser(user)
                        .ownerName(user.getFullName())
                        .eventId(eventId)
                        .totalBudget(config.getBudgetPerTeam())
                        .remainingBudget(config.getBudgetPerTeam())
                        .spent(0L)
                        .build());

        team.setCaptainNomination(nominate);
        if (teamName != null && !teamName.isEmpty()) {
            team.setTeamName(teamName);
        } else if (team.getTeamName() == null) {
            team.setTeamName(user.getFullName() + "'s Team");
        }

        if (!nominate) {
            team.setCaptainConfirmation(false);
        }

        SportsAuctionTeam saved = teamRepo.save(team);
        if (nominate) {
            AuctionPlayerDefaults.withdrawTeamCaptainFromPool(config, saved, playerRepo);
        }

        auditService.record(
            com.manacommunity.api.security.AuditAction.CAPTAIN_NOMINATED,
            com.manacommunity.api.security.AuditModule.AUCTION,
            "SportsAuctionTeam", String.valueOf(saved.getId()),
            null,
            "teamName=" + saved.getTeamName() + ", nominated=" + nominate);

        try {
            if (nominate) {
                notificationService.createNotification(
                        user.getId(), NotificationType.CAPTAIN_NOMINATED, NotificationCategory.AUCTION,
                        "Captain Nomination Submitted",
                        "You've been nominated as captain for " + saved.getTeamName(),
                        null, ReferenceType.AUCTION_TEAM, saved.getId(),
                        NotificationPriority.NORMAL, null, null);
            }
        } catch (Exception e) {
            log.warn("Failed to persist captain-nomination notification", e);
        }

        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionTeam> getMyNominations(Long userId) {
        return teamRepo.findByOwnerUserIdOrCaptainUserId(userId, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsAuctionTeam> getCaptainRegistration(Long userId) {
        return teamRepo.findByOwnerUserIdOrCaptainUserId(userId, userId);
    }

    @Override
    @Transactional
    public void leaveTeam(Long teamId, Long userId) {
        SportsAuctionTeam team = teamRepo.findByIdForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("AuctionTeam", teamId));
        if (team.getOwnerUser() != null && team.getOwnerUser().getId().equals(userId)) {
            throw new com.manacommunity.api.exception.InvalidInputException("Team owner cannot leave. Use dissolve instead.");
        }
        if (team.getConfig() != null && team.getConfig().getStatus() == SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new com.manacommunity.api.exception.AuctionStateException("Cannot leave a team while the auction is live.");
        }
        var players = team.getPlayers();
        if (players != null) {
            for (var player : players) {
                if (player.getUser() != null && player.getUser().getId().equals(userId)) {
                    long sold = player.getSoldPrice() != null ? player.getSoldPrice() : 0L;
                    player.setAssignedTeam(null);
                    player.setStatus(com.manacommunity.api.sports.model.SportsAuctionPlayer.PlayerStatus.QUEUED);
                    long currentRemaining = team.getRemainingBudget() != null ? team.getRemainingBudget() : 0L;
                    team.setRemainingBudget(currentRemaining + sold);
                    team.setSpent(Math.max(0L, (team.getSpent() != null ? team.getSpent() : 0L) - sold));
                    player.setSoldPrice(null);
                }
            }
        }
        teamRepo.save(team);
        log.info("User {} left team {}", userId, teamId);
    }

    @Override
    @Transactional
    public void dissolveTeam(Long teamId, Long ownerUserId) {
        SportsAuctionTeam team = teamRepo.findByIdForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("AuctionTeam", teamId));
        // A team with no captain has nobody to do this, so any organiser allowed here may.
        boolean hasCaptain = team.getOwnerUser() != null || team.getCaptainUser() != null;
        if (hasCaptain && (team.getOwnerUser() == null || !team.getOwnerUser().getId().equals(ownerUserId))) {
            throw new com.manacommunity.api.exception.InvalidInputException("Only the team owner can dissolve this team.");
        }
        if (team.getConfig() != null && team.getConfig().getStatus() == SportsAuctionConfig.AuctionStatus.LIVE) {
            throw new com.manacommunity.api.exception.AuctionStateException("Cannot dissolve a team while the auction is live.");
        }
        var players = team.getPlayers();
        if (players != null) {
            for (var player : players) {
                player.setAssignedTeam(null);
                player.setStatus(com.manacommunity.api.sports.model.SportsAuctionPlayer.PlayerStatus.QUEUED);
                player.setSoldPrice(null);
            }
        }
        teamRepo.delete(team);
        log.info("Team {} dissolved by user {}", teamId, ownerUserId);
    }

    /** Mirrors AuctionConfigModal.tsx's DEFAULT_CATEGORY_PRESETS so an auto-provisioned
     *  config (see nominateCaptain above) isn't left with an empty category list. */
    private static List<String> defaultCategoriesForSport(String sportName) {
        String key = sportName == null ? "" : sportName.toLowerCase().trim();
        if (key.contains("cricket")) return List.of("Batsmen", "Bowlers", "All-rounders", "Wicket-Keepers");
        if (key.contains("badminton")) return List.of("Men's Singles", "Women's Singles", "Men's Doubles", "Mixed Doubles");
        if (key.contains("football")) return List.of("Forwards", "Midfielders", "Defenders", "Goalkeepers");
        if (key.contains("volleyball")) return List.of("Attackers / Spikers", "Setters", "Blockers", "Liberos");
        return List.of("General");
    }
}
