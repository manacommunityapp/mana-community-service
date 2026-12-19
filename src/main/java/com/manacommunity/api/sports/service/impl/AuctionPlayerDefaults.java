package com.manacommunity.api.sports.service.impl;

import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionConfigCategory;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.repository.SportsAuctionConfigCategoryRepository;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.util.AuctionCaptains;
import com.manacommunity.api.user.model.AppUser;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Category, role, and pool backfill helpers for auction players created from event registrations. */
final class AuctionPlayerDefaults {

    private AuctionPlayerDefaults() {
    }

    /** An unknown sport counts as cricket, which was the only behaviour before. */
    static boolean isCricket(SportsAuctionConfig config) {
        var sport = config.getSport() != null ? config.getSport()
                : (config.getEvent() != null ? config.getEvent().getSport() : null);
        return sport == null || sport.getName() == null || sport.getName().toLowerCase().contains("cricket");
    }

    static String category(SportsAuctionConfig config, String registrationRole, List<String> configCategories) {
        if (isCricket(config)) {
            if ("Bowler".equalsIgnoreCase(registrationRole)) return "Bowler";
            if ("All-rounder".equalsIgnoreCase(registrationRole)) return "All-rounder";
            if ("Wicket Keeper".equalsIgnoreCase(registrationRole)) return "Wicket Keeper";
            return "Batsmen";
        }
        return configCategories.stream()
                .filter(c -> c.equalsIgnoreCase(registrationRole))
                .findFirst()
                .orElse(configCategories.isEmpty() ? "General" : configCategories.get(0));
    }

    static String role(SportsAuctionConfig config, String registrationRole) {
        if (registrationRole != null) return registrationRole;
        return isCricket(config) ? "Batsman" : "Player";
    }

    /**
     * Backfills any CONFIRMED event registrations that are not yet in the auction player pool
     * (e.g. registrations confirmed before the auction config existed or was linked to the event).
     */
    static int syncMissingConfirmedRegistrations(
            SportsAuctionConfig config,
            SportsEventRegistrationRepository registrationRepo,
            SportsAuctionPlayerRepository playerRepo,
            SportsAuctionConfigCategoryRepository categoryRepo,
            SportsAuctionTeamRepository teamRepo) {
        if (config == null || config.getId() == null || config.getEvent() == null || config.getEvent().getId() == null) {
            return 0;
        }
        List<SportsEventRegistration> registrations = registrationRepo.findByEventIdAndStatus(
                config.getEvent().getId(), SportsEventRegistration.RegistrationStatus.CONFIRMED);
        if (registrations == null || registrations.isEmpty()) {
            return 0;
        }

        List<SportsAuctionPlayer> existing = playerRepo.findByConfigId(config.getId());
        Set<String> known = existing.stream()
                .map(p -> playerKey(p.getUser(), p.getPlayerName()))
                .collect(Collectors.toCollection(HashSet::new));
        List<String> categories = categoryRepo.findByConfigId(config.getId()).stream()
                .map(SportsAuctionConfigCategory::getCategoryName)
                .toList();
        List<SportsAuctionTeam> teams = teamRepo.findByConfigIdOrderByTeamName(config.getId());

        int order = existing.size();
        int added = 0;
        int basePrice = config.getBasePrice() != null ? config.getBasePrice() : 1000;
        for (SportsEventRegistration reg : registrations) {
            String name = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                    ? reg.getPlayerName().trim()
                    : (reg.getUser() != null ? reg.getUser().getFullName() : null);
            if (name == null || name.isBlank() || !known.add(playerKey(reg.getUser(), name))) {
                continue;
            }
            if (AuctionCaptains.isCaptainRegistration(reg)
                    || AuctionCaptains.isCaptainEntry(reg.getUser(), name, teams)) {
                continue;
            }

            playerRepo.save(SportsAuctionPlayer.builder()
                    .config(config)
                    .community(config.getCommunity() != null ? config.getCommunity() : config.getEvent().getCommunity())
                    .user(reg.getUser())
                    .playerName(name)
                    .category(category(config, reg.getRole(), categories))
                    .playerRole(role(config, reg.getRole()))
                    .age(reg.getAge())
                    .basePrice(basePrice)
                    .cricheroesUrl(reg.getCricheroesUrl())
                    .cricheroesId(reg.getCricheroesId())
                    .verifiedAt(reg.getVerifiedAt())
                    .statsJson("{}")
                    .queueOrder(++order)
                    .status(SportsAuctionPlayer.PlayerStatus.QUEUED)
                    .uploadedAt(LocalDateTime.now())
                    .build());
            added++;
        }
        return added;
    }

    /**
     * Withdraws any queued or unsold pool entry matching the given team's captain (adult self or
     * family-member captain via {@code team.getOwnerName()}).
     */
    static void withdrawTeamCaptainFromPool(
            SportsAuctionConfig config,
            SportsAuctionTeam team,
            SportsAuctionPlayerRepository playerRepo) {
        if (config == null || config.getId() == null || team == null) {
            return;
        }
        for (SportsAuctionPlayer player : playerRepo.findByConfigId(config.getId())) {
            if (player.getStatus() != SportsAuctionPlayer.PlayerStatus.QUEUED
                    && player.getStatus() != SportsAuctionPlayer.PlayerStatus.PASSED) {
                continue;
            }
            if (AuctionCaptains.isCaptainEntry(player, List.of(team))) {
                player.setStatus(SportsAuctionPlayer.PlayerStatus.WITHDRAWN);
                playerRepo.save(player);
            }
        }
    }

    private static String playerKey(AppUser user, String playerName) {
        return (user != null ? user.getId() : null) + "|"
                + (playerName == null ? "" : playerName.trim().toLowerCase());
    }
}
