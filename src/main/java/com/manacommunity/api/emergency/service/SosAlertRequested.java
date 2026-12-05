package com.manacommunity.api.emergency.service;

/**
 * Raised when an SOS is triggered or escalated. Carries plain values so delivery can run after
 * commit without loading anything lazily.
 */
public record SosAlertRequested(
        Long incidentId,
        Long communityId,
        Long residentUserId,
        String residentName,
        String location,
        String emergencyType,
        boolean escalation) {
}
