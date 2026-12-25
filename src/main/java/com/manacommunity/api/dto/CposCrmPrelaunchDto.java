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
public class CposCrmPrelaunchDto {
    private Long id;
    private String projectName;
    private String fullName;
    private String phone;
    private String email;
    private String preferredConfig;
    private Integer budgetLakhs;
    private String source;
    private String status;
    private Long convertedLeadId;
    private String notes;
    private LocalDateTime createdAt;
}
