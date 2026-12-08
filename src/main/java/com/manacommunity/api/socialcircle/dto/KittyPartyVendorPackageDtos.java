package com.manacommunity.api.socialcircle.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class KittyPartyVendorPackageDtos {

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VendorPackageResponse {
        private Long id;
        private Long communityId;
        private Long vendorId;
        private String category;
        private String packageName;
        private String description;
        private String priceRange;
        private BigDecimal unitPrice;
        private String pricingUnit;
        private BigDecimal gstRate;
        private BigDecimal platformFeePercent;
        private String hsnSacCode;
        private String contactPerson;
        private String contactPhone;
        private String sampleMenu;
        private BigDecimal rating;
        private Boolean isActive;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateVendorPackageRequest {
        @NotBlank(message = "Category is required")
        private String category;

        @NotBlank(message = "Package name is required")
        private String packageName;

        private String description;
        private String priceRange;
        private BigDecimal unitPrice;
        private String pricingUnit;
        private BigDecimal gstRate;
        private BigDecimal platformFeePercent;
        private String hsnSacCode;
        private String contactPerson;
        private String contactPhone;
        private String sampleMenu;
        private BigDecimal rating;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InquireVendorPackageRequest {
        private Long packageId;
        private Long eventId;
        private String preferredDate;
        private Integer estimatedGuests;
        private String notes;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateVendorBookingRequest {
        private Long kittyEventId;

        @Min(value = 1, message = "Guest count must be at least 1")
        private Integer guestCount;

        private LocalDate eventDate;
        private String notes;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VendorBookingResponse {
        private Long id;
        private Long circleId;
        private Long kittyEventId;
        private Long packageId;
        private String packageName;
        private Long communityId;
        private Long bookedByUserId;
        private String bookedByName;
        private Long vendorId;
        private Integer guestCount;
        private LocalDate eventDate;
        private BigDecimal baseAmount;
        private BigDecimal taxAmount;
        private BigDecimal platformFeeAmount;
        private BigDecimal totalAmount;
        private String status;
        private String paymentStatus;
        private Long paymentOrderId;
        private Long journalEntryId;
        private String notes;
        private LocalDateTime createdAt;
    }
}
