package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmUnitDto {
    private Long id;
    private String projectName;
    private String tower;
    private Integer floorNumber;
    private String unitNumber;
    private String configuration;
    private Integer carpetAreaSqft;
    private BigDecimal basePriceLakhs;
    private String status;
    private Long heldByLeadId;
    private LocalDateTime holdExpiresAt;
}
