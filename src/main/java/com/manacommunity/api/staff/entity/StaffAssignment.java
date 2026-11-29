package com.manacommunity.api.staff.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;

@Entity
@Table(name = "staff_assignment",
    indexes = {
        @Index(name = "idx_sa_staff", columnList = "staff_id"),
        @Index(name = "idx_sa_community", columnList = "community_id")
    })
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class StaffAssignment {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "staff_id", nullable = false)
    private Long staffId;

    @Column(nullable = false)
    private Long communityId;

    @Column(length = 50)
    private String role;

    @Column(name = "shift_definition_id")
    private Long shiftDefinitionId;

    private LocalDate startDate;
    private LocalDate endDate;

    @Builder.Default
    private boolean isPrimary = false;

    @Builder.Default
    private boolean isActive = true;
}
