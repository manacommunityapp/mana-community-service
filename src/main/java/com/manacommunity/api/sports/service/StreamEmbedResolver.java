package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.model.StreamPlatform;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Turns a link pasted by an organiser into a player address. Only YouTube and Twitch are accepted: the
 * players frame this address, and the web apps' security policy allows no other video site.
 */
public final class StreamEmbedResolver {

    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern CHANNEL = Pattern.compile("[A-Za-z0-9_]{3,25}");

    /** Twitch refuses to play unless told which site frames it, so each player appends its own {@code &parent=}. */
    private static final String TWITCH_PLAYER = "https://player.twitch.tv/?channel=";

    private StreamEmbedResolver() {
    }

    public record Embed(String embedUrl, StreamPlatform platform) {
    }

    public static Optional<Embed> resolve(String raw) {
        URI uri;
        try {
            uri = new URI(raw.trim());
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
        if (uri.getHost() == null || !"https".equalsIgnoreCase(uri.getScheme())) {
            return Optional.empty();
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^(www|m)\\.", "");
        String[] path = (uri.getPath() == null ? "" : uri.getPath()).replaceFirst("^/", "").split("/");
        return switch (host) {
            case "youtu.be" -> youtube(path[0]);
            case "youtube.com", "youtube-nocookie.com" -> path.length > 1
                    && (path[0].equals("live") || path[0].equals("embed") || path[0].equals("shorts"))
                    ? youtube(path[1])
                    : path[0].equals("watch") ? youtube(queryValue(uri.getQuery(), "v")) : Optional.empty();
            case "twitch.tv" -> path.length == 1 && CHANNEL.matcher(path[0]).matches()
                    ? Optional.of(new Embed(TWITCH_PLAYER + path[0], StreamPlatform.TWITCH))
                    : Optional.empty();
            default -> Optional.empty();
        };
    }

    private static Optional<Embed> youtube(String id) {
        return id != null && VIDEO_ID.matcher(id).matches()
                ? Optional.of(new Embed("https://www.youtube.com/embed/" + id + "?autoplay=1&playsinline=1&rel=0",
                        StreamPlatform.YOUTUBE))
                : Optional.empty();
    }

    private static String queryValue(String query, String name) {
        if (query == null) return null;
        for (String part : query.split("&")) {
            if (part.startsWith(name + "=")) return part.substring(name.length() + 1);
        }
        return null;
    }
}
