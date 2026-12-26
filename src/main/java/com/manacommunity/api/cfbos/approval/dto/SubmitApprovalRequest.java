package com.manacommunity.api.cfbos.approval.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubmitApprovalRequest {
    private String entityType;
    private Long entityId;
    private BigDecimal amount;
    private String remarks;
    /** Set by the server from the signed-in account, never read from a request body. */
    @JsonIgnore
    private Long submittedBy;
    @JsonIgnore
    private Long communityId;
}
