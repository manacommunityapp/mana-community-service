package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmBrokerPortalDto {
    private CposBrokerDto broker;
    private long activeReferrals;
    private long closedReferrals;
    private BigDecimal pendingCommissionLakhs;
    private BigDecimal approvedCommissionLakhs;
    private BigDecimal paidCommissionLakhs;
    private List<CposCrmLeadDto> leads;
    private List<CposBrokerCommissionDto> commissions;
}
