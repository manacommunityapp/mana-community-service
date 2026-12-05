package com.manacommunity.api.safety.rounds;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One walk of a patrol route by a guard. */
@Entity
@Table(name = "patrol_round")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class PatrolRound {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(name = "guard_id", nullable = false)
    private Long guardId;
    @Column(name = "guard_name", length = 150)
    private String guardName;
    @Column(name = "route_name", nullable = false, length = 150)
    private String routeName;
    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;
    @Column(name = "end_time")
    private LocalDateTime endTime;
    @Column(nullable = false, length = 20)
    private String status;
    @Column(length = 1000)
    private String summary;
}
