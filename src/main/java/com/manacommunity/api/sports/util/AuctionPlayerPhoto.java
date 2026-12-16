package com.manacommunity.api.sports.util;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import org.hibernate.LazyInitializationException;

import java.util.Collection;

/**
 * Decides which picture, if any, is shown for a player in the auction pool and on the live stage.
 *
 * <p>Only a short link to a stored picture is sent. Some profiles hold the picture inline as a
 * base64 data URI of hundreds of kilobytes, and these responses are refreshed on every bid and
 * cached, so those players are shown with initials instead.
 *
 * <p>A registration made for a family member is saved against the account holder's user, so the
 * account holder's picture is used only when the player is the account holder; when the player is
 * a saved family member, that family member's own photo URL (stored in {@code FamilyMember.avatar})
 * is used instead and never falls back to the parent's picture.
 *
 * <p>The player's user is loaded lazily, and open-in-view is off. Inside a transaction it loads on
 * demand (the live player). Outside one it cannot be read, so responses built there (sold, pass,
 * withdraw, add player) simply carry no picture rather than failing. The user must not be skipped
 * just because it has not been loaded yet: that would drop the picture from the live player too.
 */
public final class AuctionPlayerPhoto {

    public static final int MAX_URL_LENGTH = 2048;

    private AuctionPlayerPhoto() {
    }

    public static String urlFor(AppUser user, String playerName) {
        return urlFor(user, null, playerName);
    }

    public static String urlFor(AppUser user, Collection<FamilyMember> familyMembers, String playerName) {
        if (user == null) {
            return null;
        }
        String accountFullName;
        try {
            accountFullName = user.getFullName();
        } catch (LazyInitializationException e) {
            return null;
        }

        if (sameName(playerName, accountFullName)) {
            String userPic;
            try {
                userPic = user.getProfilePicUrl();
            } catch (LazyInitializationException e) {
                return null;
            }
            return sanitizePhotoUrl(userPic);
        }

        if (familyMembers != null && playerName != null && !playerName.isBlank()) {
            for (FamilyMember member : familyMembers) {
                if (member == null || !sameName(playerName, member.getName())) {
                    continue;
                }
                String memberPhoto = sanitizePhotoUrl(member.getAvatar());
                if (memberPhoto != null) {
                    return memberPhoto;
                }
            }
        }
        return null;
    }

    public static boolean isPhotoUrl(String raw) {
        return sanitizePhotoUrl(raw) != null;
    }

    public static String sanitizePhotoUrl(String raw) {
        if (raw == null) {
            return null;
        }
        String url = raw.trim();
        if (url.isEmpty() || url.length() > MAX_URL_LENGTH) {
            return null;
        }
        if (url.regionMatches(true, 0, "data:", 0, 5)
                || url.regionMatches(true, 0, "blob:", 0, 5)
                || url.regionMatches(true, 0, "javascript:", 0, 11)) {
            return null;
        }
        if (url.regionMatches(true, 0, "https://", 0, 8)
                || url.regionMatches(true, 0, "http://", 0, 7)
                || url.regionMatches(true, 0, "s3://", 0, 5)
                || url.startsWith("/")) {
            return url;
        }
        return null;
    }

    private static boolean sameName(String a, String b) {
        return a != null && b != null && !a.isBlank() && normalize(a).equals(normalize(b));
    }

    private static String normalize(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase();
    }
}
