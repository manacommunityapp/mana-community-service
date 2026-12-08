package com.manacommunity.api.pet.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class PetServiceDtos {

    private PetServiceDtos() {}

    public record PetServiceProviderDto(
            Long id,
            String name,
            String serviceType,
            String description,
            String contactNumber,
            String email,
            String clinicOrAddress,
            String priceRange,
            BigDecimal basePrice,
            BigDecimal rating,
            Integer reviewCount,
            String photoUrl,
            boolean isVerified,
            boolean isAvailable,
            String availableHours
    ) {}

    public record PetBookingRequest(
            Long petId,
            String petName,
            String userName,
            String userPhone,
            String tower,
            String flatNumber,
            LocalDate bookingDate,
            String timeSlot,
            String notes
    ) {}

    public record PetBookingDto(
            Long id,
            Long providerId,
            String providerName,
            String serviceType,
            Long petId,
            String petName,
            String userName,
            String userPhone,
            String tower,
            String flatNumber,
            String bookingDate,
            String timeSlot,
            String notes,
            String status,
            BigDecimal amount,
            LocalDateTime createdAt
    ) {}
}
