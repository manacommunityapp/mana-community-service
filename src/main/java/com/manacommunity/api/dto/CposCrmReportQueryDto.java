package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmReportQueryDto {
    private List<String> stages;
    private List<String> sources;
    private Long tagId;
    private String projectName;
    private Integer minBudgetLakhs;
    private Integer maxBudgetLakhs;
    private Integer minScore;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReportResult {
        private long totalMatched;
        private long totalBudgetLakhs;
        private double avgScore;
        private List<CposCrmLeadDto> rows;
    }
}
