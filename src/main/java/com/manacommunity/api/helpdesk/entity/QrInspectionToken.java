package com.manacommunity.api.helpdesk.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Short-lived token generated when a QR code is printed for an asset.
 * A technician scans the QR → resolves the token → opens/creates the inspection checklist.
 */
@Entity
@Table(name = "helpdesk_qr_inspection_token",
        indexes = {
                @Index(name = "idx_qr_token", columnList = "token", unique = true),
                @Index(name = "idx_qr_asset", columnList = "asset_id")
        })
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QrInspectionToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64, unique = true)
    private String token;

    @Column(name = "asset_id", nullable = false)
    private Long assetId;

    /** Pre-selected template to launch on scan; null = tech selects manually. */
    @Column(name = "template_id")
    private Long templateId;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    /** InspectionChecklist.id created when this token was consumed. */
    @Column(name = "checklist_id")
    private Long checklistId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(); }

    public boolean isExpired() {
        return LocalDateTime.now().isAfter(expiresAt);
    }

    public boolean isUsed() {
        return usedAt != null;
    }
}
