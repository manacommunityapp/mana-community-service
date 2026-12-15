package com.manacommunity.api.sports.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/** A partner-pool request, from either the requesting player's or the pool player's point of view. */
@Data
@Builder
public class PartnerRequestResponse {
    private Long id;
    private Long eventId;
    private String eventName;
    private String sportName;

    private Long targetRegistrationId;
    private String targetPlayerName;
    private String targetFlatNumber;
    private String targetGender;

    private Long requesterUserId;
    private Long requesterFamilyMemberId;
    private String requesterName;
    private String requesterFlatNumber;
    private String requesterGender;
    private boolean requesterIsFamilyMember;

    private String message;
    private String status;
    private String declineReason;

    private LocalDateTime createdAt;
    private LocalDateTime respondedAt;
    private LocalDateTime expiresAt;

    /** True when the current viewer owns the pool registration and can accept/decline. */
    private boolean canRespond;
    /** True when the current viewer sent the request and can cancel it while pending. */
    private boolean canCancel;
    /** True when the current viewer sent the request. */
    private boolean outgoing;
}
