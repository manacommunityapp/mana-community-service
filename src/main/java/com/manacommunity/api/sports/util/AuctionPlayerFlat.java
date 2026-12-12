package com.manacommunity.api.sports.util;

import com.manacommunity.api.user.model.AppUser;
import org.hibernate.LazyInitializationException;

/**
 * The block and flat shown with a player in the auction, e.g. "Block B, Flat 1008".
 *
 * <p>It is the flat of the account the player is registered under, which for a family member is the
 * household's flat. Like the picture, it is read from the lazily loaded user: it loads on demand in a
 * transaction, and is left out rather than failing once the session has closed.
 */
public final class AuctionPlayerFlat {

    private AuctionPlayerFlat() {
    }

    public static String labelFor(AppUser user) {
        if (user == null) {
            return null;
        }
        try {
            String label = SportsFormatUtils.formatBlockAndFlat(user.getBlock(), user.getFlatNo());
            return label == null || label.isBlank() ? null : label;
        } catch (LazyInitializationException e) {
            return null;
        }
    }
}
