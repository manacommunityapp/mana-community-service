package com.manacommunity.api.fresh.processing.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class RecordOutputRequest {
    private BigDecimal actualOutputQty;
    private BigDecimal wastageQty;
    private String wastageReason;
    private BigDecimal storageTempCelsius;
}