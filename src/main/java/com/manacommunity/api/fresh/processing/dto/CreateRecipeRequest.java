package com.manacommunity.api.fresh.processing.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateRecipeRequest {
    private Long vendorId;
    private String recipeCode;
    private String recipeName;
    private Long outputProductId;
    private String targetOutputUnit;
    private BigDecimal expectedYieldPercent;
    private BigDecimal storageTempMinCelsius;
    private BigDecimal storageTempMaxCelsius;
    private Integer shelfLifeHours;
    private String instructions;
}