package com.manacommunity.api.helpdesk.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Annual Maintenance Contract linked to a specific asset. */
@Entity
@Table(name = "helpdesk_asset_amc",
        indexes = @Index(name = "idx_amc_asset", columnList = "asset_id"))
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssetAmc {

    public enum AmcStatus { ACTIVE, EXPIRED, CANCELLED, PENDING_RENEWAL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "asset_id", nullable = false)
    private Asset asset;

    @Column(name = "vendor_name", nullable = false, length = 200)
    private String vendorName;

    @Column(name = "vendor_contact", length = 100)
    private String vendorContact;

    @Column(name = "contract_number", length = 100)
    private String contractNumber;

    @Column(name = "contract_start", nullable = false)
    private LocalDate contractStart;

    @Column(name = "contract_end", nullable = false)
    private LocalDate contractEnd;

    @Column(name = "annual_cost", precision = 18, scale = 2)
    private BigDecimal annualCost;

    /** Days before expiry to send a renewal reminder. */
    @Column(name = "renewal_reminder_days", nullable = false)
    @Builder.Default
    private int renewalReminderDays = 30;

    @jakarta.persistence.Column(name = "last_reminder_sent_on")
    private java.time.LocalDate lastReminderSentOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private AmcStatus status = AmcStatus.ACTIVE;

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
