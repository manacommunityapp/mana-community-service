package com.manacommunity.api.fresh.processing.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateBatchRequest {
    private Long vendorId;
    private Long recipeId;
    private Long vendorProductId;
    private LocalDate productionDate;
    private BigDecimal rawMaterialInputQty;
    private BigDecimal storageTempCelsius;
    private Instant expiryTimestamp;
    private String notes;
}