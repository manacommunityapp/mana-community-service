package com.manacommunity.api.resident.household;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HouseholdVehicleRequest {
    private String vehicleNumber;
    private String vehicleType;
    private String brandModel;
    private String color;
    private String rfidTag;
    private Boolean isActive;
}
