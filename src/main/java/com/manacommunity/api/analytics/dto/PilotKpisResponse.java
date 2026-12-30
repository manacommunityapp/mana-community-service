package com.manacommunity.api.analytics.dto;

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
public class PilotKpisResponse {

    /** Residents with a usable account in the community; what adoption is measured against. */
    private long activeResidents;
    /** Accounts created in the period. */
    private long signups;
    /** How many of those accounts booked, ordered or paid for something in the period. */
    private long activatedResidents;
    private List<FunnelStageDto> funnel;
    private TransactionsKpiDto transactions;
    private List<VendorKpiDto> vendors;
    private SupportKpiDto support;
    private RevenueKpiDto revenue;
    private List<ModuleKpiDto> modules;
    private CostCalibrationDto costCalibration;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CostCalibrationDto {
        private double gatewayMdrRate;
        private double perTxnFixedCost;
        private double moduleHostingAllocation;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FunnelStageDto {
        private String stage;
        private long count;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TransactionsKpiDto {
        private long bookingsCreated;
        private long paymentsStarted;
        private long paymentsSucceeded;
        private long paymentsFailed;
        /** Bookings and orders for which somebody started to pay, and those that got paid. */
        private long bookingsWithPaymentStarted;
        private long bookingsPaid;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VendorKpiDto {
        private String vendorId;
        private String name;
        /** MARKETPLACE or HOME_SERVICE. */
        private String kind;
        private long orders;
        /** Rates are null when there is nothing to measure them on. */
        private Double acceptanceRate;
        private Double onTimeRate;
        private Double cancellationRate;
        private Double disputeRate;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SupportKpiDto {
        private long tickets;
        /** Null when no ticket of the period has been answered, or resolved, yet. */
        private Double avgFirstResponseHours;
        private Double avgResolutionHours;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RevenueKpiDto {
        /** What residents paid, less refunds. */
        private BigDecimal gmv;
        /** Commission charged in seller settlements of the period; null when none was settled. */
        private BigDecimal commission;
        /** Fees the platform added to payments. */
        private BigDecimal convenienceFees;
        private BigDecimal subscriptionMrr;
        private long subscribers;
        private long churnedSubscribers;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ModuleKpiDto {
        private String module;
        private long activeUsers;
        private long orderCount;
        /** What residents paid for this module, less refunds. */
        private BigDecimal orderValue;
        /** What the platform earned from it (fees and commission); null when not known yet. */
        private BigDecimal revenue;
        private BigDecimal cost;
    }
}
