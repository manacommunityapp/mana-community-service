package com.manacommunity.api.sports.util;

import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.user.model.AppUser;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Captains lead their teams, so they are not auctioned as players. Captains are identified by:
 * a player who registered with the role "Captain", a confirmed/nominated captain registration,
 * or the account and captain name (user fullName or team ownerName for family-member captains)
 * on an auction team.
 *
 * <p>A captain's account can also hold registrations for non-captain family members; those are
 * different people and stay in the pool. Only the captain's own entry is left out.
 * "Vice Captain" is a player like any other.
 */
public final class AuctionCaptains {

    private AuctionCaptains() {
    }

    /**
     * Whether a team takes part in the auction: its captain was nominated and confirmed. These are the
     * teams the auction screens list; a team still waiting for confirmation is not on them and must
     * not hold the others up (for example, under the squad limit).
     */
    public static boolean takesPartInAuction(SportsAuctionTeam team) {
        return Boolean.TRUE.equals(team.getCaptainNomination()) && Boolean.TRUE.equals(team.getCaptainConfirmation());
    }

    /** The accounts that own or captain any of the teams. */
    public static Set<Long> captainUserIds(Collection<SportsAuctionTeam> teams) {
        Set<Long> ids = new HashSet<>();
        for (SportsAuctionTeam team : teams) {
            if (team.getOwnerUser() != null && team.getOwnerUser().getId() != null) {
                ids.add(team.getOwnerUser().getId());
            }
            if (team.getCaptainUser() != null && team.getCaptainUser().getId() != null) {
                ids.add(team.getCaptainUser().getId());
            }
        }
        return ids;
    }

    /** The role a player picks at registration to say they are their team's captain. */
    public static boolean isCaptainRole(String role) {
        return role != null && role.trim().equalsIgnoreCase("captain");
    }

    /** True when a registration itself marks the participant as captain. */
    public static boolean isCaptainRegistration(SportsEventRegistration reg) {
        return reg != null && (isCaptainRole(reg.getRole())
                || Boolean.TRUE.equals(reg.getCaptainNomination())
                || Boolean.TRUE.equals(reg.getCaptainConfirmation()));
    }

    /** Normalized {@code userId|playerName} keys for registrations nominated or confirmed as captain. */
    public static Set<String> captainRegistrationKeys(Collection<SportsEventRegistration> registrations) {
        if (registrations == null || registrations.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> keys = new HashSet<>();
        for (SportsEventRegistration reg : registrations) {
            if (reg == null) continue;
            if (!Boolean.TRUE.equals(reg.getCaptainNomination())
                    && !Boolean.TRUE.equals(reg.getCaptainConfirmation())) {
                continue;
            }
            String name = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                    ? reg.getPlayerName()
                    : (reg.getUser() != null ? reg.getUser().getFullName() : null);
            String key = registrationKey(reg.getUser(), name);
            if (key != null) {
                keys.add(key);
            }
        }
        return keys;
    }

    /** True when {@code playerName} is the captain's own registration rather than a family member's. */
    public static boolean isCaptainEntry(AppUser user, String playerName, Set<Long> captainUserIds) {
        if (user == null || user.getId() == null || !captainUserIds.contains(user.getId())) {
            return false;
        }
        String fullName = user.getFullName();
        return playerName != null && fullName != null && normalize(playerName).equals(normalize(fullName));
    }

    public static boolean isCaptainEntry(SportsAuctionPlayer player, Set<Long> captainUserIds) {
        return isCaptainRole(player.getPlayerRole())
                || isCaptainEntry(player.getUser(), player.getPlayerName(), captainUserIds);
    }

    /**
     * Team-aware captain check: matches both adult self-registrations ({@code user.getFullName()})
     * and family-member captains (such as Under-18 captains where {@code team.getOwnerName()} holds
     * the child's name under a parent's account), while keeping non-captain siblings in the pool.
     */
    public static boolean isCaptainEntry(AppUser user, String playerName, Collection<SportsAuctionTeam> teams) {
        return isCaptainEntry(user, playerName, teams, Collections.emptySet());
    }

    public static boolean isCaptainEntry(AppUser user, String playerName,
                                         Collection<SportsAuctionTeam> teams,
                                         Set<String> captainRegistrationKeys) {
        if (user == null || user.getId() == null || playerName == null || playerName.isBlank()) {
            return false;
        }
        if (captainRegistrationKeys != null && !captainRegistrationKeys.isEmpty()) {
            String key = registrationKey(user, playerName);
            if (key != null && captainRegistrationKeys.contains(key)) {
                return true;
            }
        }
        if (teams == null || teams.isEmpty()) {
            return false;
        }
        String normalizedPlayer = normalize(playerName);
        Long userId = user.getId();
        for (SportsAuctionTeam team : teams) {
            if (team == null) continue;
            boolean sameAccount = (team.getOwnerUser() != null && userId.equals(team.getOwnerUser().getId()))
                    || (team.getCaptainUser() != null && userId.equals(team.getCaptainUser().getId()));
            if (!sameAccount) {
                continue;
            }
            String fullName = user.getFullName();
            if (fullName != null && !fullName.isBlank() && normalizedPlayer.equals(normalize(fullName))) {
                return true;
            }
            String ownerName = team.getOwnerName();
            if (ownerName != null && !ownerName.isBlank() && normalizedPlayer.equals(normalize(ownerName))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isCaptainEntry(SportsAuctionPlayer player, Collection<SportsAuctionTeam> teams) {
        return isCaptainEntry(player, teams, Collections.emptySet());
    }

    public static boolean isCaptainEntry(SportsAuctionPlayer player,
                                         Collection<SportsAuctionTeam> teams,
                                         Set<String> captainRegistrationKeys) {
        return isCaptainRole(player.getPlayerRole())
                || isCaptainEntry(player.getUser(), player.getPlayerName(), teams, captainRegistrationKeys);
    }

    private static String registrationKey(AppUser user, String playerName) {
        if (user == null || user.getId() == null || playerName == null || playerName.isBlank()) {
            return null;
        }
        return user.getId() + "|" + normalize(playerName);
    }

    private static String normalize(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase();
    }

    /** Display name of a team's captain (prefers family-member {@code ownerName}, then captain/owner user). */
    public static String resolveCaptainName(SportsAuctionTeam team) {
        if (team == null) return null;
        if (team.getOwnerName() != null && !team.getOwnerName().isBlank()) {
            return team.getOwnerName().trim();
        }
        if (team.getCaptainUser() != null && team.getCaptainUser().getFullName() != null
                && !team.getCaptainUser().getFullName().isBlank()) {
            return team.getCaptainUser().getFullName().trim();
        }
        if (team.getOwnerUser() != null && team.getOwnerUser().getFullName() != null
                && !team.getOwnerUser().getFullName().isBlank()) {
            return team.getOwnerUser().getFullName().trim();
        }
        return null;
    }
}
