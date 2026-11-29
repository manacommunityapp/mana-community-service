package com.manacommunity.api.helpdesk.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "helpdesk_asset",
        indexes = {
                @Index(name = "idx_asset_community", columnList = "community_id"),
                @Index(name = "idx_asset_tag", columnList = "asset_tag", unique = true)
        })
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Asset {

    public enum AssetStatus { ACTIVE, INACTIVE, UNDER_REPAIR, SCRAPPED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    /** Unique scannable tag (also encoded in QR for inspections). */
    @Column(name = "asset_tag", nullable = false, length = 50)
    private String assetTag;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 50)
    private String category;

    /** Physical location: block / common area description. */
    @Column(length = 100)
    private String location;

    @Column(name = "make", length = 100)
    private String make;

    @Column(name = "model", length = 100)
    private String model;

    @Column(name = "serial_number", length = 100)
    private String serialNumber;

    @Column(name = "purchase_date")
    private LocalDate purchaseDate;

    @Column(name = "purchase_cost", precision = 18, scale = 2)
    private BigDecimal purchaseCost;

    @Column(name = "warranty_expiry_date")
    private LocalDate warrantyExpiryDate;

    @Column(name = "warranty_vendor", length = 200)
    private String warrantyVendor;

    @Column(name = "warranty_contact", length = 100)
    private String warrantyContact;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private AssetStatus status = AssetStatus.ACTIVE;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { this.updatedAt = LocalDateTime.now(); }
}
