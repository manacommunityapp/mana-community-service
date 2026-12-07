package com.manacommunity.api.hrm.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One entry or exit of a contractor's worker, as recorded at the gate. */
@Entity
@Table(name = "hr_contractor_punch")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HrContractorPunch {

    public enum Direction { IN, OUT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "worker_id", nullable = false)
    private Long workerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 3)
    private Direction direction;

    @Column(name = "punched_at", nullable = false)
    private LocalDateTime punchedAt;

    @Column(name = "punched_by", nullable = false)
    private Long punchedBy;
}
