package com.manacommunity.api.maintenance.amc;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Warranty and maintenance-contract details of a household or society appliance. */
@Entity
@Table(name = "appliance_contract")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ApplianceContract {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;
    @Column(nullable = false, length = 20)
    private String scope;
    @Column(name = "item_name", nullable = false, length = 150)
    private String itemName;
    @Column(length = 100)
    private String brand;
    @Column(length = 100)
    private String model;
    @Column(name = "serial_number", length = 100)
    private String serialNumber;
    @Column(nullable = false, length = 30)
    private String category;
    @Column(name = "purchase_date")
    private LocalDate purchaseDate;
    @Column(name = "warranty_expiry")
    private LocalDate warrantyExpiry;
    @Column(name = "amc_start_date")
    private LocalDate amcStartDate;
    @Column(name = "amc_expiry")
    private LocalDate amcExpiry;
    @Column(name = "amc_vendor", length = 150)
    private String amcVendor;
    @Column(name = "amc_phone", length = 30)
    private String amcPhone;
    @Column(name = "amc_amount", precision = 12, scale = 2)
    private BigDecimal amcAmount;
    @Column(length = 1000)
    private String notes;
    @Column(name = "flat_number", length = 40)
    private String flatNumber;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
