package com.manacommunity.api.parking.ev.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StopChargingRequest(
        @NotNull @DecimalMin("0.0") Double finalMeterReading,
        @Size(max = 100) String stopReason
) {}
