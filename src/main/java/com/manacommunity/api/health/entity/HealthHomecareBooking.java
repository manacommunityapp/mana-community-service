package com.manacommunity.api.health.entity;

import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "health_homecare_booking", schema = "manacommunity")
@Data
@EqualsAndHashCode(callSuper = false)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthHomecareBooking extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_uuid", nullable = false, unique = true)
    @Builder.Default
    private UUID bookingUuid = UUID.randomUUID();

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "provider_id", nullable = false)
    private Long providerId;

    @Column(name = "resident_user_id", nullable = false)
    private Long residentUserId;

    @Column(name = "patient_name", nullable = false, length = 255)
    private String patientName;

    @Column(name = "service_type", nullable = false, length = 100)
    private String serviceType;

    @Column(name = "shift_type", nullable = false, length = 100)
    private String shiftType;

    @Column(name = "service_date", nullable = false, length = 40)
    private String serviceDate;

    @Column(name = "start_time", nullable = false, length = 40)
    private String startTime;

    @Column(nullable = false, length = 500)
    private String address;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(nullable = false)
    @Builder.Default
    private Integer fee = 0;

    @Column(nullable = false, length = 40)
    @Builder.Default
    private String status = "BOOKED";

    @Column(name = "caregiver_name", length = 255)
    private String caregiverName;

    @Column(name = "caregiver_phone", length = 50)
    private String caregiverPhone;
}
