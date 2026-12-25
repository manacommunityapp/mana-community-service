package com.manacommunity.api.hrm.dto;

import lombok.Data;

@Data
public class CheckOutRequest {
    private Double latitude;
    private Double longitude;
    private String deviceId;
    private String source;

    /** Media id of the selfie taken for this punch. Required when source is SELFIE. */
    private String selfieMediaId;

    /** Optional base64 selfie capture for server-side biometric face verification when enabled. */
    private String selfieBase64;

    /** When the phone recorded the punch while offline; omit for a live punch. Accepted up to 24 hours late. */
    private java.time.LocalDateTime capturedAt;

    /** The phone's id for an offline punch, so a punch synced twice is recorded once. */
    private String offlinePunchId;
}
