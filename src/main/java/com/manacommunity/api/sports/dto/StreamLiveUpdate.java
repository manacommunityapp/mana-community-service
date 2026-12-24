package com.manacommunity.api.sports.dto;

/**
 * Pushed to a stream's topic. A STATE update carries the stream without its chat, so that one chat
 * line does not resend the whole conversation to every viewer.
 */
public record StreamLiveUpdate(Type type, SportsStreamResponse stream, SportsStreamResponse.MessageDto message) {

    public enum Type { STATE, MESSAGE }
}
