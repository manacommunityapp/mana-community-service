package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposBrokerDto {
    private Long id;
    @NotBlank @Size(max = 200)
    private String brokerName;
    @Size(max = 200)
    private String firmName;
    @Size(max = 30)
    private String phone;
    @Email @Size(max = 320)
    private String email;
    @DecimalMin("0.0") @DecimalMax("100.0")
    private BigDecimal commissionRate;
    private int totalLeads;
    private int closedLeads;
    private BigDecimal totalCommissionLakhs;
    private List<CposBrokerCommissionDto> commissions;
}
