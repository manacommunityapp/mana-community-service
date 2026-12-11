package com.manacommunity.api.sports.service.impl;

import com.manacommunity.api.sports.model.SportsAuctionConfig;

import java.util.List;

/** Category and role for an auction player created from an event registration. */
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
}
