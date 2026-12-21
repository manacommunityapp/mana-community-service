package com.manacommunity.api.health.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

/** What a society admin sends and sees when setting up a doctor. */
public final class HealthDoctorAdminDtos {

    private HealthDoctorAdminDtos() {}

    public record AddDoctorRequest(
            @NotBlank(message = "Enter the doctor's name.") @Size(max = 255) String name,
            @NotBlank(message = "Enter a phone number.")
            @Pattern(regexp = "\\+?[0-9]{10,15}", message = "Enter a valid phone number.") String phone,
            @NotBlank(message = "Enter a specialty.") @Size(max = 100) String specialty,
            @Size(max = 150) String qualifications,
            @Min(0) @Max(80) Integer experienceYears,
            @NotBlank(message = "Enter the medical registration number.") @Size(max = 100) String registrationNumber,
            @NotBlank(message = "Enter the medical council.") @Size(max = 255) String medicalCouncil,
            @NotBlank(message = "Enter the clinic name.") @Size(max = 255) String clinicName,
            @NotBlank(message = "Enter the clinic address.") @Size(max = 255) String clinicAddress,
            @NotNull(message = "Enter the consultation fee.")
            @DecimalMin(value = "0", message = "The fee cannot be negative.")
            @DecimalMax(value = "100000", message = "That fee is too high.") BigDecimal consultationFee) {}

    /**
     * Weekly hours, the same on every chosen day.
     *
     * @param days 1 is Monday and 7 is Sunday
     */
    public record DoctorHoursRequest(
            @NotEmpty(message = "Choose at least one day.") Set<@NotNull @Min(1) @Max(7) Integer> days,
            LocalTime morningStart, LocalTime morningEnd,
            LocalTime eveningStart, LocalTime eveningEnd,
            @Min(value = 5, message = "Slots must be at least 5 minutes.")
            @Max(value = 120, message = "Slots cannot be longer than 2 hours.") int slotMinutes) {}

    /**
     * @param accountName whose login gets this doctor's appointments; null until one is linked
     */
    public record DoctorAdminView(
            Long id, String name, String phone, String specialty, String registrationNumber, String medicalCouncil,
            BigDecimal consultationFee, boolean verified, String accountName, List<HoursView> hours) {}

    public record HoursView(
            int day, LocalTime morningStart, LocalTime morningEnd,
            LocalTime eveningStart, LocalTime eveningEnd, int slotMinutes) {}
}
