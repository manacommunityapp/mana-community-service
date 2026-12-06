package com.manacommunity.api.gate.ops;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Permission to carry goods in or out through the gate on a given day. */
@Entity
@Table(name = "material_gate_pass")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class MaterialGatePass {

    public enum Status { REQUESTED, APPROVED, REJECTED, CLEARED, CANCELLED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "requested_by_name", length = 150)
    private String requestedByName;

    @Column(name = "flat_number", length = 40)
    private String flatNumber;

    /** IN or OUT. */
    @Column(nullable = false, length = 10)
    private String direction;

    @Column(nullable = false, length = 500)
    private String description;

    /** One item per line. */
    @Column(length = 2000)
    private String items;

    @Column(name = "vehicle_number", length = 20)
    private String vehicleNumber;

    @Column(name = "carrier_name", length = 150)
    private String carrierName;

    @Column(name = "carrier_phone", length = 30)
    private String carrierPhone;

    @Column(name = "expected_date", nullable = false)
    private LocalDate expectedDate;

    @Column(name = "pass_code", nullable = false, length = 12)
    private String passCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "decided_by", length = 150)
    private String decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 300)
    private String decisionNote;

    @Column(name = "cleared_by", length = 150)
    private String clearedBy;

    @Column(name = "cleared_at")
    private LocalDateTime clearedAt;

    @Column(length = 100)
    private String gate;

    @Column(name = "clearance_note", length = 300)
    private String clearanceNote;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Version
    @Column(nullable = false)
    private Long version;
}
