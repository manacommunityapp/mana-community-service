package com.manacommunity.api.staff.termination.entity;

import com.manacommunity.api.staff.enums.TerminationStepType;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_termination_step")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class TerminationStep {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long requestId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TerminationStepType stepType;

    @Column(length = 20)
    @Builder.Default
    private String status = "PENDING";

    @Column(columnDefinition = "TEXT")
    private String notes;

    private Long completedBy;
    private LocalDateTime completedAt;
}
