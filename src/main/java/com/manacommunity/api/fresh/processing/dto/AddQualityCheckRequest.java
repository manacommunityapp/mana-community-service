package com.manacommunity.api.fresh.processing.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class AddQualityCheckRequest {
    private String checkName;
    private String measuredValue;
    private Boolean isPassed;
    private Long checkedByUserId;
    private String notes;
}