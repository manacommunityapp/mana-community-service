package com.manacommunity.api.sports.dto;
import com.manacommunity.api.dto.ContactDto;
import com.manacommunity.api.dto.SponsorDto;


import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * DTO for creating/updating a sports event.
 * Enriched with all additional fields required by the frontend/service layers.
 */
@Data
public class SportsEventRequest {
    @NotBlank
    private String name;
    
    @NotNull
    private Long sportId;
    
    @NotNull
    private Long communityId;
    
    @NotNull
    private LocalDate eventDateStart;
    
    @NotNull
    private LocalDate eventDateEnd;
    
    private LocalDate registrationDateStart;
    private LocalDate registrationDateEnd;
    private Long venueId;
    
    @Min(2)
    private Integer maxParticipants;
    
    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = SportsFormatDeserializer.class)
    private String format;
    private String tournamentType;
    private List<Long> categoryIds;
    private List<SportsNotificationScheduleDto> notifications;
    private List<Long> disputeCommitteeIds;
    
    private Integer minPlayers;
    private Integer maxPlayers;

    /** Optional target number of teams for the event. */
    @Min(1)
    private Integer requiredTeams;

    /** Optional server-enforced registration fee (null or 0 keeps free/unpriced event behavior). */
    @DecimalMin("0.00")
    private BigDecimal registrationFee;
    private String gender;
    private LocalDate playersBorn;
    private List<SponsorDto> sponsors;

    private String contactName;
    private String contactNumber;
    private String contactEmail;
    private String contactTitle;
    private java.util.List<ContactDto> contacts;
    private String otherContacts;
    private Boolean auctionEnabled;
    private Boolean auction;
    private Boolean captainNominationOpen;
    private String bannerImage;
    private String tournamentLevel;
    private String description;
    private Boolean allowAdminChat;
    private String startTime;
    private String dueTime;
    
    private Integer minAge;
    private Integer maxAge;

    /**
     * When true (default), self-registrations land as PENDING and need organiser
     * confirmation; when false they auto-confirm. Null is treated as true.
     */
    private Boolean adminApprovalRequired;

    /**
     * When true (default), mixed doubles events enforce complementary genders (1 Male + 1 Female).
     */
    private Boolean mandatoryMixedDoubles;

    /**
     * When true (default), younger players can opt for higher age categories.
     */
    private Boolean allowHigherAgeCategory;

    /**
     * When true (default / Option B), players can register in multiple different formats (1 Singles + 1 Doubles).
     */
    private Boolean allowMultipleCategories;

    private Long tournamentId;

    public void setFormat(String format) {
        this.format = format;
    }

    public void setFormat(List<String> formats) {
        if (formats == null || formats.isEmpty()) {
            this.format = null;
        } else {
            this.format = String.join(",", formats);
        }
    }
}
