package com.manacommunity.api.dto;

import jakarta.validation.constraints.NotNull;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SubscribeVehiclePlanRequest {
    @NotNull
    private Long planCatalogId;

    @NotNull
    private Long vehicleId;

    /** Ignored: the plan starts once it is paid through the payments API. Kept so older apps can still send it. */
    private String paymentReference;
}
