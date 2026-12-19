package com.manacommunity.api.socialhub.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SocialHubDtos {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateCircleRequest {
        @NotBlank(message = "Circle name is required")
        @Size(min = 2, max = 150, message = "Circle name must be between 2 and 150 characters")
        private String name;

        @Size(max = 4000, message = "Description is too long")
        private String description;

        @Size(max = 50, message = "Category code is too long")
        private String categoryCode;

        @Pattern(regexp = "(?i)COMMUNITY_PUBLIC|PRIVATE|INVITE_ONLY", message = "Invalid privacy type")
        private String privacyType;

        private Boolean approvalRequired;

        @Min(value = 1, message = "maxMembers must be positive")
        @Max(value = 100000, message = "maxMembers is too large")
        private Integer maxMembers;

        private Boolean allowExternalMembers;

        @Min(value = 0, message = "maxExternalMembers cannot be negative")
        @Max(value = 100000, message = "maxExternalMembers is too large")
        private Integer maxExternalMembers;

        @Size(max = 500, message = "Cover image URL is too long")
        private String coverImageUrl;

        @Size(max = 50, message = "Timezone is too long")
        private String timezone;

        private Set<String> enabledCapabilities;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateCircleRequest {
        @Size(min = 2, max = 150, message = "Circle name must be between 2 and 150 characters")
        private String name;

        @Size(max = 4000, message = "Description is too long")
        private String description;

        @Size(max = 50, message = "Category code is too long")
        private String categoryCode;

        @Pattern(regexp = "(?i)COMMUNITY_PUBLIC|PRIVATE|INVITE_ONLY", message = "Invalid privacy type")
        private String privacyType;

        private Boolean approvalRequired;

        @Min(value = 1, message = "maxMembers must be positive")
        @Max(value = 100000, message = "maxMembers is too large")
        private Integer maxMembers;

        private Boolean allowExternalMembers;

        @Min(value = 0, message = "maxExternalMembers cannot be negative")
        @Max(value = 100000, message = "maxExternalMembers is too large")
        private Integer maxExternalMembers;

        @Size(max = 500, message = "Cover image URL is too long")
        private String coverImageUrl;

        @Size(max = 50, message = "Timezone is too long")
        private String timezone;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateCapabilitiesRequest {
        @NotEmpty(message = "At least one capability must be supplied")
        private Map<String, Boolean> capabilities;

        private Map<String, Map<String, Object>> config;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CapabilityResponse {
        private String capabilityCode;
        private Boolean enabled;
        private Map<String, Object> config;
        private OffsetDateTime enabledAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CircleResponse {
        private Long id;
        private Long communityId;
        private String name;
        private String description;
        private String categoryCode;
        private String privacyType;
        private Boolean approvalRequired;
        private Integer maxMembers;
        private Boolean allowExternalMembers;
        private Integer maxExternalMembers;
        private String coverImageUrl;
        private String timezone;
        private String status;
        private Long createdById;
        private String createdByName;
        private OffsetDateTime createdAt;
        private OffsetDateTime updatedAt;
        private String currentUserRole;
        @JsonProperty("isMember")
        private Boolean isMember;
        private Long currentMembersCount;
        private Long externalMembersCount;
        private List<CapabilityResponse> capabilities;
        private String legacySourceSystem;
        private Long legacySourceId;
        private Long legacyKittyCircleId;
        private Long legacySocialGroupId;
    }

    /**
     * Lightweight rollout/config payload used by web and mobile clients to decide
     * whether to render the canonical Social Hub or the legacy social/kitty UI.
     * It intentionally contains no member or financial data.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class HubBootstrapResponse {
        private Long communityId;
        private Boolean enabled;
        private Boolean readEnabled;
        private Boolean writeEnabled;
        private String canonicalBasePath;
        private List<String> supportedCapabilities;
        private List<String> readableCapabilities;
        private List<String> writableCapabilities;
        private Boolean legacyFallbackAvailable;
        private OffsetDateTime generatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MemberResponse {
        private Long memberId;
        private Long userId;
        private String fullName;
        private String roleCode;
        private String status;
        @JsonProperty("isExternal")
        private Boolean isExternal;
        private String externalSocietyName;
        private OffsetDateTime joinedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateMemberRequest {
        @Pattern(regexp = "(?i)ADMIN|TREASURER|HOST|MEMBER|GUEST", message = "Invalid member role")
        private String roleCode;

        @Pattern(regexp = "(?i)ACTIVE|SUSPENDED", message = "Invalid member status")
        private String status;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TransferOwnershipRequest {
        @NotNull(message = "Target userId is required")
        private Long userId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JoinRequestCreateRequest {
        @Size(max = 500, message = "Join request message is too long")
        private String message;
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
        private String message;
        private String status;
        private Long reviewedByUserId;
        private OffsetDateTime reviewedAt;
        private OffsetDateTime createdAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InvitationCreateRequest {
        private Long invitedUserId;

        @Email(message = "Invited email is invalid")
        @Size(max = 255, message = "Invited email is too long")
        private String invitedEmail;

        @Size(max = 30, message = "Invited phone is too long")
        private String invitedPhone;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InvitationResponse {
        private Long id;
        private Long circleId;
        private String circleName;
        private Long invitedUserId;
        private String invitedEmail;
        private String invitedPhone;
        private Long invitedByUserId;
        private String status;
        private OffsetDateTime expiresAt;
        private OffsetDateTime acceptedAt;
        private OffsetDateTime createdAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InvitationCreatedResponse {
        private InvitationResponse invitation;
        private String inviteToken;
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
    public static class DashboardResponse {
        private Long communityId;
        private Long totalMyCircles;
        private Long discoverableCircles;
        private Long pendingInvitations;
        private Long pendingJoinRequestsForMyCircles;
        private Long activeKittyCycles;
        private OffsetDateTime generatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CircleAnalyticsResponse {
        private Long circleId;
        private Long activeMemberCount;
        private Long externalMemberCount;
        private Map<String, Long> activeRoleCounts;
        private List<String> enabledCapabilities;
        private Long activeKittyCycles;
        private OffsetDateTime generatedAt;
    }
}
