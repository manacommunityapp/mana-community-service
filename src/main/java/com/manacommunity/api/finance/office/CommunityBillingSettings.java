package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** How one society words its invoices, charges late payment and treats money paid in advance. */
@Entity
@Table(name = "community_billing_settings")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CommunityBillingSettings {

    @Id
    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "society_name", length = 150)
    private String societyName;

    @Column(length = 300)
    private String address;

    @Column(length = 20)
    private String gstin;

    @Column(name = "gst_registered")
    private Boolean gstRegistered;

    @Column(name = "annual_turnover", precision = 14, scale = 2)
    private BigDecimal annualTurnover;

    @Column(name = "gst_turnover_threshold", precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal gstTurnoverThreshold = new BigDecimal("2000000.00");

    @Column(name = "footer_text", length = 300)
    private String footerText;

    @Column(name = "upi_id", length = 100)
    private String upiId;

    @Column(name = "show_upi_qr", nullable = false)
    private boolean showUpiQr;

    @Column(name = "auto_use_advance", nullable = false)
    private boolean autoUseAdvance;

    /** NONE, FIXED or PERCENT (of what is still owed). */
    @Column(name = "late_fee_type", nullable = false, length = 10)
    @Builder.Default
    private String lateFeeType = "NONE";

    @Column(name = "late_fee_value", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal lateFeeValue = BigDecimal.ZERO;

    @Column(name = "late_fee_grace_days", nullable = false)
    private int lateFeeGraceDays;

    @Column(name = "late_fee_cap", precision = 12, scale = 2)
    private BigDecimal lateFeeCap;

    @Column(name = "late_fee_due_days", nullable = false)
    @Builder.Default
    private int lateFeeDueDays = 15;

    /** Account billed for registered flats that have no owner on record, such as the builder's. */
    @Column(name = "vacant_flats_payer_email", length = 255)
    private String vacantFlatsPayerEmail;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "updated_by")
    private Long updatedBy;
}
