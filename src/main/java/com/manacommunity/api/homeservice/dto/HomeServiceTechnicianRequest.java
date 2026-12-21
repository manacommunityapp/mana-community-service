package com.manacommunity.api.homeservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A technician an admin adds to the society. */
public record HomeServiceTechnicianRequest(
        @NotBlank(message = "Enter the technician's name.") @Size(max = 150) String displayName,
        @NotBlank(message = "Enter a phone number.")
        @Pattern(regexp = "\\+?[0-9]{10,15}", message = "Enter a valid phone number.") String phone,
        @NotBlank(message = "Choose a service.") @Size(max = 64) String categoryId) {}
