package com.manacommunity.api.groupbuying.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderDisputeRequest {
    @NotBlank
    private String orderId;
    @NotBlank
    private String dealId;
    private String dealTitle;
    private String residentName;
    private String flat;
    @NotBlank @Size(max = 500)
    private String reason;
    @Size(max = 30)
    private String requestedResolution;
    @DecimalMin(value = "0.00")
    private BigDecimal claimAmount;
    @Size(max = 2000)
    private String description;
}
