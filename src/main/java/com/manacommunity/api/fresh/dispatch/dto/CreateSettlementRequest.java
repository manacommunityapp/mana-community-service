package com.manacommunity.api.fresh.dispatch.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSettlementRequest {
    private Long vendorId;
    private LocalDate settlementPeriodStart;
    private LocalDate settlementPeriodEnd;
    private BigDecimal grossSalesAmount;
    private BigDecimal manaCommissionAmount;
    private BigDecimal deliveryFeesCollected;
    private BigDecimal gatewayFeesDeducted;
    private BigDecimal refundClawbacksAmount;
}