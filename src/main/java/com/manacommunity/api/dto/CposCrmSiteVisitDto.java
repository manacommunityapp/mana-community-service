package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmSiteVisitDto {
    private Long id;
    private Long leadId;
    private String leadName;
    private Long unitId;
    private String unitNumber;
    private String projectName;
    private String agentName;
    private LocalDateTime scheduledAt;
    private Integer durationMin;
    private String status;
    private String notes;
    private String feedback;
}
