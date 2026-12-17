package com.manacommunity.api.socialcircle.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

public class KittyPartyCircleDtos {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateCircleRequest {
        @NotBlank(message = "Circle name is required")
        @Size(min = 3, max = 150, message = "Circle name must be between 3 and 150 characters")
        private String circleName;

        private String description;

        @NotBlank(message = "Category code is required")
        private String categoryCode; // KITTY_PARTY, LADIES_CLUB, BOOK_CLUB, FITNESS_SPORTS, SENIOR_CITIZENS, GENERAL_SOCIAL

        @NotBlank(message = "Privacy type is required")
        private String privacyType; // COMMUNITY_PUBLIC, PRIVATE, INVITE_ONLY

        private Boolean approvalRequired;
        private Integer maxMembers;
        private Boolean allowExternalMembers;
        private Integer maxExternalMembers;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateCircleRequest {
        private String circleName;
        private String description;
        private String categoryCode;
        private String privacyType;
        private Boolean approvalRequired;
        private Integer maxMembers;
        private Boolean allowExternalMembers;
        private Integer maxExternalMembers;
        private String status;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CircleResponse {
        private Long id;
        private Long communityId;
        private String circleName;
        private String description;
        private String categoryCode;
        private String privacyType;
        private Boolean approvalRequired;
        private Integer maxMembers;
        private Boolean allowExternalMembers;
        private Integer maxExternalMembers;
        private Long externalMembersCount;
        private Long currentMembersCount;
        private String status;
        private Long createdById;
        private String createdByName;
        private LocalDateTime createdAt;
        private String currentUserRole; // e.g. OWNER, ADMIN, MEMBER or null
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MemberResponse {
        private Long memberId;
        private Long userId;
        private String fullName;
        private String phone;
        private String roleCode;
        private String membershipStatus;
        private LocalDateTime joinedAt;
        private String flatUnit;
        private Boolean isExternal;
        private Long sponsorUserId;
        private String sponsorName;
        private String externalSocietyName;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InviteRequest {
        private Long invitedUserId;
        @Size(max = 20, message = "Phone number is too long")
        private String invitedPhone;
        @Size(max = 120, message = "Invitee name is too long")
        private String invitedFullName;
        private Boolean isExternal;
        @Size(max = 150, message = "Society name is too long")
        private String externalSocietyName;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JoinRequestPayload {
        @Size(max = 500, message = "Join request message is too long")
        private String requestMessage;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AcceptInvitationRequest {
        @NotBlank(message = "inviteToken is required")
        @Size(max = 256, message = "inviteToken is too long")
        private String inviteToken;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JoinRequestResponse {
        private Long id;
        private Long circleId;
        private Long userId;
        private String fullName;
        private String phone;
        private String requestMessage;
        private String status;
        private LocalDateTime createdAt;
    }
}
