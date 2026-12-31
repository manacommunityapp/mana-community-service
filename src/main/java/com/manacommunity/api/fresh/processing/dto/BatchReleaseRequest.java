package com.manacommunity.api.fresh.processing.dto;

import com.manacommunity.api.fresh.processing.model.ReleaseDecision;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchReleaseRequest {
    private Long releasedByUserId;
    private ReleaseDecision releaseDecision;
    private BigDecimal temperatureVerifiedCelsius;
    private String remarks;
}