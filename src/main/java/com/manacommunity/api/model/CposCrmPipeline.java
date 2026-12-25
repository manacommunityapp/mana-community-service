package com.manacommunity.api.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "cpos_crm_pipeline")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmPipeline {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "project_name", length = 160)
    private String projectName;

    @Column(name = "pipeline_type", nullable = false, length = 40)
    @Builder.Default
    private String pipelineType = "SALE";

    @Column(name = "stages_json", nullable = false, columnDefinition = "TEXT")
    private String stagesJson;

    @Column(name = "is_default", nullable = false)
    @Builder.Default
    private boolean defaultPipeline = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
