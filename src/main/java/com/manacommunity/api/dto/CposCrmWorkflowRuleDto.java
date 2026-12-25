package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmWorkflowRuleDto {
    private Long id;
    private String name;
    private String triggerEvent;
    private String conditionStage;
    private Integer conditionMinBudgetLakhs;
    private String actionType;
    private Map<String, Object> actionConfig;
    private boolean active;
    private int executionCount;
}
