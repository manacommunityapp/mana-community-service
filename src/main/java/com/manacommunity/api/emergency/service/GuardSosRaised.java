package com.manacommunity.api.emergency.service;

/** Raised when a guard presses their own SOS. */
public record GuardSosRaised(Long sosId, Long communityId, Long guardUserId, String message) {
}
