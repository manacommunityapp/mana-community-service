package com.manacommunity.api.dto;

import lombok.Data;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Data
public class CposCrmLeadRequest {
    @NotBlank @Size(max = 200)
    private String leadName;
    @Email @Size(max = 320)
    private String email;
    @Size(max = 30)
    private String phone;
    @Size(max = 80)
    private String source;
    @Size(max = 40)
    private String leadType;
    @Min(0)
    private Integer budgetLakhs;
    @Size(max = 80)
    private String budgetDisplay;
    @Size(max = 120)
    private String assignedTo;
    private Long pipelineId;
    @Size(max = 160)
    private String projectName;
    private Long unitId;
    @Size(max = 80)
    private String unitNumber;
}
