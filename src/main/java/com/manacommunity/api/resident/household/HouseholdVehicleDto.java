package com.manacommunity.api.resident.household;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HouseholdVehicleDto {
    private Long id;
    private Long householdId;
    private String vehicleNumber;
    private String vehicleType;
    private String brandModel;
    private String color;
    private String rfidTag;
    private Boolean isActive;
    private LocalDateTime createdAt;
}
