package com.manacommunity.api.visitor.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

/**
 * Public DTO for visitor pass API responses.
 *
 * <p><strong>Privacy rules:</strong>
 * <ul>
 *   <li>OTP is NEVER returned after the initial creation response.</li>
 *   <li>{@code encryptedToken} is NEVER returned (internal implementation detail).</li>
 *   <li>{@code visitorPhone} should be masked by the service layer for security-guard
 *       callers; full for the resident owner and admins.</li>
 * </ul>
 */
@Data
@Builder
public class VisitorPassResponse {

    /** Null for a group invite, which has its own check-in and must not be mistaken for a pass. */
    private Long id;
    /** True when a looked-up code belongs to a group invite. */
    private boolean groupInvite;
    private String passCode;
    private String idempotencyKey;
    private String visitorName;
    /** Masked phone for security guards (98****10); full for resident/admin. */
    private String visitorPhone;
    private String vehicleNumber;
    private String purpose;
    private String passType;
    private String status;
    private String expectedAt;
    private String checkedInAt;
    private String checkedOutAt;
    private String flatNumber;
    private Long residentId;
    private String residentName;
    private Long communityId;
    private String createdAt;
    private String otpExpiresAt;
    private String gateIn;
    private String gateOut;
    private String guardIn;
    private String guardOut;
    private String towerArrivedAt;
    private String towerGuard;
    private String visitorPhoto;
    private Long parcelRecordId;
    private String parcelCollectionOtp;

    /**
     * Plain OTP — populated ONLY at pass creation time (create / createWalkIn).
     * This field is always {@code null} on all subsequent reads.
     */
    private String otpOnCreation;

    @JsonProperty("otp")
    public String getOtp() {
        return otpOnCreation;
    }
}
