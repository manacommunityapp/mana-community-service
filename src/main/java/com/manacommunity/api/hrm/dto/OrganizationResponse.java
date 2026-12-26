package com.manacommunity.api.hrm.dto;

import com.manacommunity.api.hrm.enums.HrOrganizationType;
import com.manacommunity.api.hrm.enums.HrmRole;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class OrganizationResponse {
    private Long id;
    private Long communityId;
    private String organizationName;
    private HrOrganizationType organizationType;
    private String gstNumber;
    private String registrationNumber;
    private String contactEmail;
    private String contactPhone;
    private String address;
    private Boolean isActive;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    /** The caller's highest HR role in this organisation; empty when they do not work there. Only set in the list. */
    private HrmRole myRole;
}
