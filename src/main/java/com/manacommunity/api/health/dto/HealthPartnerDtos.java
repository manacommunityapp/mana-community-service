package com.manacommunity.api.health.dto;

import com.manacommunity.api.health.enums.HealthEnums.LabCollectionStatus;
import com.manacommunity.api.health.enums.HealthEnums.ProviderCategory;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** DTOs for society admins, verified partners, and residents booking local lab & home-care services. */
public final class HealthPartnerDtos {

    private HealthPartnerDtos() {}

    public record AddPartnerRequest(
            @NotNull(message = "Choose a partner type.") ProviderCategory category,
            @NotBlank(message = "Enter the partner name.") @Size(max = 255) String name,
            @NotBlank(message = "Enter a contact phone number.")
            @Pattern(regexp = "\\+?[0-9]{10,15}", message = "Enter a valid phone number.") String phone,
            @Size(max = 255) String email,
            @Size(max = 255) String address,
            @Size(max = 500) String bioSummary,
            @Size(max = 64) String serviceRole,
            @Min(0) @Max(100000) Integer hourlyRate,
            @Min(0) @Max(1000000) Integer dailyRate) {}

    public record HealthPartnerAdminView(
            Long id,
            ProviderCategory category,
            String name,
            String phone,
            String email,
            String address,
            String bioSummary,
            String serviceRole,
            Integer hourlyRate,
            Integer dailyRate,
            boolean verified,
            String accountName,
            long packageCount) {}

    public record LabPackageView(
            String id,
            Long providerId,
            String providerName,
            String name,
            String category,
            int price,
            int originalPrice,
            int testCount,
            List<String> testsIncluded,
            boolean homeCollectionAvailable,
            boolean fastingRequired,
            Integer fastingHours,
            int reportTurnaroundHours) {}

    public record CreateLabPackageRequest(
            Long providerId,
            @NotBlank(message = "Enter the package name.") @Size(max = 255) String name,
            @Size(max = 64) String category,
            @NotNull(message = "Enter the package price.") @Min(1) @Max(500000) Integer price,
            @Min(1) @Max(500000) Integer originalPrice,
            List<@Size(max = 120) String> testsIncluded,
            @Min(1) @Max(720) Integer reportTurnaroundHours,
            Boolean fastingRequired,
            @Min(0) @Max(48) Integer fastingHours) {}

    public record PartnerLabBookingView(
            UUID bookingUuid,
            Long providerId,
            String packageName,
            String collectionDate,
            String collectionSlot,
            String address,
            String specialInstructions,
            Integer price,
            LabCollectionStatus status,
            String phlebotomistName,
            String phlebotomistPhone,
            String reportUrl,
            LocalDateTime bookedAt,
            String residentName,
            String residentPhone) {}

    public record AssignStaffRequest(
            @NotBlank(message = "Enter the assignee's name.") @Size(max = 150) String name,
            @Size(max = 50) String phone) {}

    public record AssignCollectorRequest(
            @NotBlank(message = "Enter the collector's name.") @Size(max = 150) String collectorName,
            @Size(max = 50) String collectorPhone) {}

    public record AssignCaregiverRequest(
            @NotBlank(message = "Enter the caregiver's name.") @Size(max = 150) String caregiverName,
            @Size(max = 50) String caregiverPhone) {}

    public record UpdateLabStatusRequest(
            @NotNull(message = "Choose a status.") LabCollectionStatus status,
            @Size(max = 2000) String reportUrl) {}

    public record HomecareProviderView(
            String id,
            String name,
            String role,
            int experienceYears,
            double rating,
            boolean verifiedHealthcareBadge,
            String licenseNumber,
            int dailyRate,
            int hourlyRate,
            boolean available,
            String description) {}

    public record BookHomecareRequest(
            @NotBlank(message = "Choose a home-care partner.") String providerId,
            @NotBlank(message = "Enter the patient's name.") @Size(max = 255) String patientName,
            @NotBlank(message = "Choose the care service type.") @Size(max = 100) String serviceType,
            @NotBlank(message = "Choose the shift.") @Size(max = 100) String shiftType,
            @NotBlank(message = "Choose a service date.") @Size(max = 40) String serviceDate,
            @NotBlank(message = "Choose a start time.") @Size(max = 40) String startTime,
            @NotBlank(message = "Enter the flat or house address.") @Size(max = 500) String address,
            @Size(max = 2000) String notes) {}

    public record HomecareBookingView(
            UUID bookingUuid,
            Long providerId,
            String providerName,
            String patientName,
            String serviceType,
            String shiftType,
            String serviceDate,
            String startTime,
            String address,
            String notes,
            int fee,
            String status,
            String caregiverName,
            String caregiverPhone,
            String residentName,
            String residentPhone,
            LocalDateTime createdAt) {}

    public record UpdateHomecareStatusRequest(
            @NotBlank(message = "Choose a status.") String status) {}
}
