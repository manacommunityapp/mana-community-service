package com.manacommunity.api.cfbos.billing.entity;
import com.manacommunity.api.cfbos.billing.enums.BillingRunStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity(name = "CfbosBillingRun")
@Table(name = "cfbos_billing_run")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class BillingRun {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** The society being billed; empty on runs from before this was recorded. */
    @Column(name = "community_id") private Long communityId;
    @Column(nullable = false, unique = true, length = 30) private String runNumber;
    @Column(name = "idempotency_key", length = 100, unique = true) private String idempotencyKey;
    @Column(nullable = false) private LocalDate billingPeriodStart;
    @Column(nullable = false) private LocalDate billingPeriodEnd;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "billing_schedule_id")
    private BillingSchedule billingSchedule;
    @Builder.Default private String runType = "REGULAR";
    @Enumerated(EnumType.STRING)
    @Builder.Default private BillingRunStatus status = BillingRunStatus.DRAFT;
    @Builder.Default private Integer totalProperties = 0;
    @Builder.Default private BigDecimal totalAmount = BigDecimal.ZERO;
    @Builder.Default private BigDecimal totalTax = BigDecimal.ZERO;
    @Builder.Default private Boolean autoSend = false;
    private Long executedBy;
    private LocalDateTime executedAt;
    @Column(columnDefinition = "TEXT") private String errorLog;
    @OneToMany(mappedBy = "billingRun", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    @Builder.Default private List<BillingRunLine> lines = new ArrayList<>();
    private Long createdBy;
    private LocalDateTime createdAt;
    private Long updatedBy;
    private LocalDateTime updatedAt;
    @PrePersist protected void onCreate() { createdAt = updatedAt = LocalDateTime.now(); }
    @PreUpdate protected void onUpdate() { updatedAt = LocalDateTime.now(); }
}
