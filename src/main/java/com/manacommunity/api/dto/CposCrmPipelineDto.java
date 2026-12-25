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
public class CposCrmPipelineDto {
    private Long id;
    private String name;
    private String projectName;
    private String pipelineType;
    private boolean defaultPipeline;
    private List<StageDef> stages;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StageDef {
        private String key;
        private String label;
        private int probabilityPct;
    }
}
