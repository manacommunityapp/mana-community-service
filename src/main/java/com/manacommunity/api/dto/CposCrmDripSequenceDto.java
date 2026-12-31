package com.manacommunity.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmDripSequenceDto {
    private Long id;
    @NotBlank @Size(max = 160)
    private String name;
    @NotBlank @Size(max = 40)
    private String triggerStage;
    private boolean active;
    @Size(max = 50) private List<@Valid StepDto> steps;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StepDto {
        private Long id;
        @Min(0) private int delayDays;
        @NotBlank @Size(max = 300)
        private String subject;
        @NotBlank @Size(max = 50000)
        private String bodyHtml;
    }
}
