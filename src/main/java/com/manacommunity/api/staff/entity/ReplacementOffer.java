package com.manacommunity.api.staff.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_replacement_offer")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ReplacementOffer {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long leaveRequestId;
    private Long absentStaffId;

    @Column(nullable = false)
    private Long offeredToStaffId;

    private Long communityId;

    private LocalDate shiftDate;
    private Long shiftDefinitionId;

    @Column(length = 20)
    @Builder.Default
    private String status = "PENDING";

    @Builder.Default
    private LocalDateTime offeredAt = LocalDateTime.now();

    private LocalDateTime respondedAt;
    private LocalDateTime escalatedAt;
}
