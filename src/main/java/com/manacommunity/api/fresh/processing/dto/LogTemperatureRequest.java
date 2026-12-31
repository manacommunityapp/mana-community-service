package com.manacommunity.api.fresh.processing.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogTemperatureRequest {
    private BigDecimal loggedTempCelsius;
    private String locationTag;
    private Long loggedByUserId;
}