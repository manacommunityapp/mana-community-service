package com.manacommunity.api.staff.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalTime;

@Entity
@Table(name = "staff_shift_definition")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ShiftDefinition {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long communityId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false)
    private LocalTime shiftStart;

    @Column(nullable = false)
    private LocalTime shiftEnd;

    /** Shift duration in fractional hours for OT calculation. */
    @Builder.Default
    private double durationHours = 8.0;

    /** Minutes after shiftStart before punch-in counts as HALF_DAY. */
    @Builder.Default
    private int lateThresholdMinutes = 15;

    /** Minutes after shiftStart before punch-in counts as ABSENT. */
    @Builder.Default
    private int absentThresholdMinutes = 120;

    @Builder.Default
    private boolean isActive = true;
}
