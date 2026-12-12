package com.manacommunity.api.sports.util;

import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.user.model.AppUser;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Captains lead their teams, so they are not auctioned as players. Two kinds of entry are captains:
 * a player who registered with the role "Captain", and the account that owns or captains a team.
 *
 * <p>A captain's account can also hold registrations for family members; those are different
 * people and stay in the pool. Only the entry whose name is the captain's own is left out.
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

    private static String normalize(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase();
    }
}
