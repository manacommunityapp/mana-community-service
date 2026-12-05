package com.manacommunity.api.safety.rounds;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A checkpoint visited or skipped during a round. */
@Entity
@Table(name = "patrol_round_stop")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class PatrolRoundStop {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "round_id", nullable = false)
    private Long roundId;
    @Column(name = "checkpoint_id")
    private Long checkpointId;
    @Column(name = "checkpoint_name", nullable = false, length = 150)
    private String checkpointName;
    @Column(nullable = false, length = 20)
    private String status;
    private Double latitude;
    private Double longitude;
    @Column(length = 500)
    private String notes;
    @Column(name = "logged_at", nullable = false)
    private LocalDateTime loggedAt;
}
