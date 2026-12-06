package com.manacommunity.api.gate.ops;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A water tanker, diesel supplier, garbage truck or similar vehicle that came through the gate. */
@Entity
@Table(name = "utility_vehicle_entry")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class UtilityVehicleEntry {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "vehicle_type", nullable = false, length = 30)
    private String vehicleType;

    @Column(name = "vehicle_number", nullable = false, length = 20)
    private String vehicleNumber;

    @Column(name = "driver_name", length = 150)
    private String driverName;

    @Column(name = "driver_phone", length = 30)
    private String driverPhone;

    @Column(length = 150)
    private String supplier;

    @Column(precision = 12, scale = 2)
    private BigDecimal quantity;

    @Column(length = 20)
    private String unit;

    @Column(length = 300)
    private String notes;

    @Column(length = 100)
    private String gate;

    @Column(name = "entered_at", nullable = false)
    private LocalDateTime enteredAt;

    @Column(name = "exited_at")
    private LocalDateTime exitedAt;

    @Column(name = "logged_by", length = 150)
    private String loggedBy;

    @Column(name = "exit_logged_by", length = 150)
    private String exitLoggedBy;
}
