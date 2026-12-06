package com.manacommunity.api.visitor.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** What a guard sees when a group of guests arrives together. No host personal data. */
@Data
@Builder
public class GroupEntryView {
    private Long inviteId;
    private String title;
    private String eventDate;
    private String status;
    private String hostName;
    private String flatNumber;
    private int totalGuests;
    private int checkedInCount;
    private List<Guest> guests;

    @Data
    @Builder
    public static class Guest {
        private Long id;
        private String name;
        private String vehicleNumber;
        private boolean checkedIn;
        private String checkedInAt;
        private boolean hasEntryPhoto;
    }
}
