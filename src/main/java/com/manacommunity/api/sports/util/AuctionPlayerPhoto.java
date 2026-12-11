package com.manacommunity.api.sports.util;

import com.manacommunity.api.user.model.AppUser;
import org.hibernate.Hibernate;
import org.hibernate.LazyInitializationException;

/**
 * Decides which picture, if any, is shown for a player in the auction pool and on the live stage.
 *
 * <p>Only a short link to a stored picture is sent. Some profiles hold the picture inline as a
 * base64 data URI of hundreds of kilobytes, and these responses are refreshed on every bid and
 * cached, so those players are shown with initials instead.
 *
 * <p>A registration made for a family member is saved against the account holder's user, so the
 * account's picture is used only when the player is the account holder.
 *
 * <p>The player's user is loaded lazily, and open-in-view is off, so outside a transaction it
 * cannot be read. Responses built there (sold, pass, withdraw, add player) simply carry no picture
 * rather than failing; the player list and the live player are built where the user is available.
 */
public final class AuctionPlayerPhoto {

    public static final int MAX_URL_LENGTH = 2048;

    private AuctionPlayerPhoto() {
    }

    public static String urlFor(AppUser user, String playerName) {
        if (user == null || !Hibernate.isInitialized(user)) {
            return null;
        }
        String url;
        try {
            url = user.getProfilePicUrl();
        } catch (LazyInitializationException e) {
            return null;
        }
        if (url == null) {
            return null;
        }
        url = url.trim();
        if (url.isEmpty() || url.length() > MAX_URL_LENGTH || url.regionMatches(true, 0, "data:", 0, 5)) {
            return null;
        }
        try {
            return sameName(playerName, user.getFullName()) ? url : null;
        } catch (LazyInitializationException e) {
            return null;
        }
    }

    private static boolean sameName(String a, String b) {
        return a != null && b != null && !a.isBlank() && normalize(a).equals(normalize(b));
    }

    private static String normalize(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase();
    }
}
