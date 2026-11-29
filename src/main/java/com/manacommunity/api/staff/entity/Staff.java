package com.manacommunity.api.staff.entity;

import com.manacommunity.api.staff.enums.StaffCategory;
import com.manacommunity.api.staff.enums.StaffStatus;
import com.manacommunity.api.staff.enums.PoliceVerificationStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_member",
    uniqueConstraints = @UniqueConstraint(name = "uk_staff_code", columnNames = "employee_code"))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class Staff {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 100)
    private String fullName;

    @Column(length = 15)
    private String phone;

    @Column(length = 100)
    private String email;

    @Column(name = "employee_code", nullable = false, length = 30)
    private String employeeCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private StaffCategory category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private StaffStatus status = StaffStatus.ACTIVE;

    private LocalDate hireDate;

    // Guard-specific
    @Column(length = 50)
    private String licenseNumber;

    @Builder.Default
    private boolean weaponPermit = false;

    @Column(length = 50)
    private String assignedGate;

    @Column(length = 100)
    private String patrolRoute;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    @Builder.Default
    private PoliceVerificationStatus policeVerificationStatus = PoliceVerificationStatus.PENDING;

    // Housekeeping-specific
    @Column(length = 200)
    private String assignedBlocks;

    @Column(length = 200)
    private String cleaningSchedule;

    @Column(length = 200)
    private String supplyKit;

    // Maintenance-specific
    @Column(length = 200)
    private String skillset;

    @Column(length = 200)
    private String toolsIssued;

    @Column
    private Long complaintQueueId;

    // Vendor-deployed specific
    @Column
    private Long vendorId;

    @Column(length = 100)
    private String vendorContractRef;

    @Column(precision = 10, scale = 2)
    private BigDecimal billableRate;

    @Column(length = 100)
    private String replacementPolicy;

    @Column(nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
