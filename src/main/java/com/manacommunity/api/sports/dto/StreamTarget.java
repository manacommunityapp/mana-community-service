package com.manacommunity.api.sports.dto;

/** What a live stream belongs to: a tournament match or a community event. */
public record StreamTarget(Kind kind, Long id) {

    public enum Kind { MATCH, EVENT }

    public static StreamTarget match(Long id) {
        return new StreamTarget(Kind.MATCH, id);
    }

    public static StreamTarget event(Long id) {
        return new StreamTarget(Kind.EVENT, id);
    }

    public String topic() {
        return (kind == Kind.MATCH ? "/topic/match/" : "/topic/events/") + id + "/stream";
    }
}
