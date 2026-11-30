package com.manacommunity.api.amenity.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Individual booking record on a {@link FacilitySlot}.
 *
 * <p>Enables multi-capacity facilities (e.g. 4 badminton courts represented under one
 * facility/slot or individual units) to track multiple simultaneous resident holders
 * up to {@code FacilitySlot.capacity}.</p>
 */
@Entity
@Table(name = "facility_slot_reservations", uniqueConstraints = {
    @UniqueConstraint(name = "uq_slot_reservation_ref", columnNames = {"booking_reference"})
}, indexes = {
    @Index(name = "idx_slot_res_slot_status", columnList = "slot_id, status"),
    @Index(name = "idx_slot_res_resident", columnList = "slot_id, resident_id, status")
})
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class FacilitySlotReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "slot_id", nullable = false)
    private Long slotId;

    @Column(name = "facility_id", nullable = false)
    private Long facilityId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "resident_id", nullable = false)
    private Long residentId;

    @Column(name = "flat_no", length = 20)
    private String flatNo;

    @Column(name = "booking_reference", nullable = false, length = 40)
    private String bookingReference;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "BOOKED";

    @Column(name = "booked_at", nullable = false)
    @Builder.Default
    private Instant bookedAt = Instant.now();

    @Column(name = "cancelled_at")
    private Instant cancelledAt;
}
