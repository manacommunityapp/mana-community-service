package com.manacommunity.api.parking.ev.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record StartChargingRequest(
        @NotNull @Positive Long chargerId,
        @Positive Long vehicleId,
        @DecimalMin("0.0")
        Double currentMeterReading
) {}
