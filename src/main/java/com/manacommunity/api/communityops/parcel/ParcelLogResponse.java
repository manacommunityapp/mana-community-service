package com.manacommunity.api.communityops.parcel;

import java.time.Instant;

/** Staff-facing parcel projection. Pickup OTPs are never returned to the gate UI. */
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

    static ParcelLogResponse from(ParcelLog parcel) {
        return new ParcelLogResponse(
                parcel.getId(), parcel.getCommunityId(), parcel.getFlatNumber(), parcel.getResidentUserId(),
                parcel.getSenderName(), parcel.getCourierName(), parcel.getTrackingNumber(), parcel.getDescription(),
                parcel.getStatus() == null ? null : parcel.getStatus().name(), parcel.getReceivedBy(),
                parcel.getReceivedAt(), parcel.getNotifiedAt(), parcel.getPickedUpBy(), parcel.getPickedUpAt(),
                parcel.getImageKey(), parcel.getNotes(), parcel.getCreatedAt());
    }
}
