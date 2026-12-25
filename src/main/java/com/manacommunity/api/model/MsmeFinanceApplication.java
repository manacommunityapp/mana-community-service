package com.manacommunity.api.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "msme_finance_applications")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MsmeFinanceApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "applicant_user_id", nullable = false)
    private Long applicantUserId;

    @Column(name = "applicant_name", nullable = false, length = 120)
    private String applicantName;

    @Column(name = "applicant_phone", length = 30)
    private String applicantPhone;

    @Column(name = "product_id", nullable = false, length = 60)
    private String productId;

    @Column(name = "product_title", nullable = false, length = 160)
    private String productTitle;

    @Column(name = "partner_name", nullable = false, length = 100)
    private String partnerName;

    @Column(name = "requested_amount", precision = 14, scale = 2)
    private BigDecimal requestedAmount;

    @Column(name = "tenure_months")
    private Integer tenureMonths;

    @Column(name = "gst_number", length = 30)
    private String gstNumber;

    @Column(length = 800)
    private String notes;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "REQUESTED";

    @Column(name = "partner_reference", length = 80)
    private String partnerReference;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
