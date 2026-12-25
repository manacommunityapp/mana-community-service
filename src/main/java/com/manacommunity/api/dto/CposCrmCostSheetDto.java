package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmCostSheetDto {
    private Long leadId;
    private String leadName;
    private String unitNumber;
    private String projectName;
    private BigDecimal basePriceLakhs;
    private BigDecimal floorRiseLakhs;
    private BigDecimal amenitiesAndParkingLakhs;
    private BigDecimal taxableValueLakhs;
    private BigDecimal gstPct;
    private BigDecimal gstLakhs;
    private BigDecimal stampDutyPct;
    private BigDecimal stampDutyLakhs;
    private BigDecimal registrationLakhs;
    private BigDecimal totalAllInclusiveLakhs;
    private List<PaymentMilestone> paymentPlan;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentMilestone {
        private String milestone;
        private BigDecimal percentage;
        private BigDecimal amountLakhs;
    }
}
