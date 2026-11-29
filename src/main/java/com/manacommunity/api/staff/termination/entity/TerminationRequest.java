package com.manacommunity.api.staff.termination.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_termination_request")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class TerminationRequest {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long staffId;

    private Long communityId;

    @Column(columnDefinition = "TEXT")
    private String reason;

    private LocalDate effectiveDate;
    private boolean noticeServed;
    private Long initiatedBy;

    @Column(length = 30)
    @Builder.Default
    private String status = "DRAFT";

    private BigDecimal finalSettlementAmount;

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime completedAt;
}
