package com.manacommunity.api.sports.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Body for a player asking to join an open partner-pool entry. */
@Data
public class CreatePartnerRequestRequest {
    @NotNull
    private Long targetRegistrationId;

    /** Set when the request is made on behalf of a family member. */
    private Long requesterFamilyMemberId;

    @Size(max = 500)
    private String message;
}
