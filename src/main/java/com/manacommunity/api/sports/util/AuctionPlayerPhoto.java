package com.manacommunity.api.sports.util;

import com.manacommunity.api.user.model.AppUser;

/**
 * Decides which picture, if any, is shown for a player in the auction pool and on the live stage.
 *
 * <p>Only a short link to a stored picture is sent. Some profiles hold the picture inline as a
 * base64 data URI of hundreds of kilobytes, and these responses are refreshed on every bid and
 * cached, so those players are shown with initials instead.
 *
 * <p>A registration made for a family member is saved against the account holder's user, so the
 * account's picture is used only when the player is the account holder.
 */
public final class AuctionPlayerPhoto {

    public static final int MAX_URL_LENGTH = 2048;

    private AuctionPlayerPhoto() {
    }

    public static String urlFor(AppUser user, String playerName) {
        if (user == null) {
            return null;
        }
        String url = user.getProfilePicUrl();
        if (url == null) {
            return null;
        }
        url = url.trim();
        if (url.isEmpty() || url.length() > MAX_URL_LENGTH || url.regionMatches(true, 0, "data:", 0, 5)) {
            return null;
        }
        return sameName(playerName, user.getFullName()) ? url : null;
    }

    private static boolean sameName(String a, String b) {
        return a != null && b != null && !a.isBlank() && normalize(a).equals(normalize(b));
    }

    private static String normalize(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase();
    }
}
