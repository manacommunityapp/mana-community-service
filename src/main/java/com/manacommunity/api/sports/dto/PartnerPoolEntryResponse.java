package com.manacommunity.api.sports.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/** A solo doubles entry that other players can ask to partner with. */
@Data
@Builder
public class PartnerPoolEntryResponse {
    private Long registrationId;
    private Long eventId;
    private String eventName;
    private String sportName;
    private String playerName;
    private String flatNumber;
    private String gender;
    private Integer age;
    private String categoryName;
    private String matchType;
    private LocalDateTime registeredAt;
    /** Number of players who have already asked to partner with this entry. */
    private long pendingRequests;
    /** True when the viewing player already has a pending request on this entry. */
    private boolean requestSent;
}
