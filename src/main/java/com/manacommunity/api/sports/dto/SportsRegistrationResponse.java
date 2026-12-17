package com.manacommunity.api.sports.dto;

import lombok.*;

import java.time.LocalDateTime;

@Data
@Builder
public class SportsRegistrationResponse {
    private Long id;
    private EventRef event;
    private UserRef user;
    private CategoryRef category;
    private Long formatId;
    private String matchType;
    private FormatRef format;
    private UserRef partner;
    private FamilyMemberRef partnerFamilyMember;
    private FamilyMemberRef familyMember;
    private Long familyMemberId;
    private Long partnerUserId;
    private Long partnerFamilyMemberId;
    private String partnerName;
    private String partnerPhone;
    private String partnerFlatNumber;
    private String partnerEmail;
    private String partnerRelation;
    private Integer partnerAge;
    private String partnerGender;
    private String status;

    private String playerName;
    private String email;
    private String relation;
    private String flatNumber;
    private Integer age;
    private String role;
    private String profilePicUrl;

    private Boolean captainNomination;
    private Boolean captainConfirmation;
    private String proposedTeamName;
    private String teamLogoUrl;
    private String teamLogoEmoji;

    private String partnerConfirmationStatus;
    private LocalDateTime partnerConfirmedAt;
    private String partnerDeclineReason;
    /** True when this solo doubles entry is in the open partner pool. */
    private Boolean lookingForPartner;

    private String cricHeroesUrl;
    private String cricHeroesId;
    private LocalDateTime verifiedAt;

    private Integer seed;
    private String registrationSource;
    private String phone;
    private String externalResponseId;
    private Boolean isExternalGuest;
    private LocalDateTime registeredAt;
    private LocalDateTime updatedAt;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EventRef {
        private Long id;
        private String name;
        private String eventDateStart;
        private String eventDateEnd;
        private String registrationDateEnd;
        private String status;
        private String registrationStatus;
        private String tournamentStatus;
        private Boolean isRegistrationOpen;
        private SportRef sport;
    }

    @Data
    @Builder
    public static class SportRef {
        private Long id;
        private String name;
    }

    @Data
    @Builder
    public static class UserRef {
        private Long id;
        private String fullName;
        private String name;
        private String email;
        private String phone;
        private String flatNo;
        private String profilePicUrl;
    }

    @Data
    @Builder
    public static class CategoryRef {
        private Long id;
        private String name;
        private String categoryType;
        private Integer minAge;
        private Integer maxAge;
        private String gender;
    }

    @Data
    @Builder
    public static class FamilyMemberRef {
        private Long id;
        private String name;
        private String relation;
        private String gender;
        private Integer age;
        private String avatar;
        private String photoUrl;
    }

    @Data
    @Builder
    public static class FormatRef {
        private Long id;
        private String format;
    }
}
