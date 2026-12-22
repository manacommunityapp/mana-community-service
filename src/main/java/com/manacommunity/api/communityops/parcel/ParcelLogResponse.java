package com.manacommunity.api.communityops.parcel;

import com.manacommunity.api.parcel.entity.ParcelRecord;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * The office parcel desk's view of a parcel, kept in its original shape for the web admin and the
 * Ops screens. Pickup codes are never included; the resident sees theirs in the Package Room.
 */
public record ParcelLogResponse(
        Long id,
        Long communityId,
        String flatNumber,
        Long residentUserId,
        String senderName,
        String courierName,
        String trackingNumber,
        String description,
        String status,
        Long receivedBy,
        Instant receivedAt,
        Instant notifiedAt,
        Long pickedUpBy,
        Instant pickedUpAt,
        String imageKey,
        String notes,
        Instant createdAt) {

    private static Instant at(LocalDateTime t) {
        return t == null ? null : t.atZone(ZoneId.systemDefault()).toInstant();
    }

    /** RECEIVED / NOTIFIED / PICKED_UP, as the office screens expect. */
    static String officeStatus(ParcelRecord p) {
        if (p.getStatus() == null) return null;
        return switch (p.getStatus()) {
            case ParcelService.COLLECTED -> "PICKED_UP";
            case ParcelService.AWAITING -> p.getResidentUserId() != null && p.getCollectionOtp() != null ? "NOTIFIED" : "RECEIVED";
            default -> p.getStatus();
        };
    }

    public static ParcelLogResponse from(ParcelRecord p) {
        return new ParcelLogResponse(
                p.getId(), p.getCommunityId(), p.getFlatNo(), p.getResidentUserId(),
                p.getSenderName(), p.getCourierName(), p.getTrackingNumber(), p.getDescription(),
                officeStatus(p), p.getReceivedByGuardId(),
                at(p.getCreatedAt()), null, p.getCollectedByUserId(), at(p.getCollectedAt()),
                p.getPhotoUrl(), p.getNotes(), at(p.getCreatedAt()));
    }
}
