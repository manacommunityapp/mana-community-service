package com.manacommunity.api.hrm.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "hr_payroll_runs",
    uniqueConstraints = @UniqueConstraint(columnNames = {"organization_id", "payroll_month", "payroll_year"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class HrPayrollRun {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "organization_id", nullable = false) private Long organizationId;
    @Column(name = "payroll_month", nullable = false) private Integer payrollMonth;
    @Column(name = "payroll_year", nullable = false) private Integer payrollYear;
    @Column(name = "status", nullable = false, length = 20) @Builder.Default private String status = "DRAFT";
    @Column(name = "total_gross", precision = 14, scale = 2) @Builder.Default private BigDecimal totalGross = BigDecimal.ZERO;
    @Column(name = "total_deductions", precision = 14, scale = 2) @Builder.Default private BigDecimal totalDeductions = BigDecimal.ZERO;
    @Column(name = "total_net", precision = 14, scale = 2) @Builder.Default private BigDecimal totalNet = BigDecimal.ZERO;
    @Column(name = "employee_count") @Builder.Default private Integer employeeCount = 0;
    @Column(name = "processed_by") private Long processedBy;
    @Column(name = "processed_at") private LocalDateTime processedAt;
    @Column(name = "approved_by") private Long approvedBy;
    @Column(name = "approved_at") private LocalDateTime approvedAt;
    @Column(name = "remarks", length = 500) private String remarks;
    /** True when the person who processed the run also approved it because the organisation had no other HR approver. */
    @Column(name = "self_approved", nullable = false) @Builder.Default private Boolean selfApproved = false;
    /**
     * Where the run stands in the society's books, filled in when runs are listed: NOT_APPLICABLE (not the
     * society's own staff), WAITING (not approved yet), POSTED, or PENDING (approved; the ledger hasn't
     * recorded it, e.g. the society's accounts aren't set up).
     */
    @Transient private String ledgerStatus;
    @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;
    @Column(name = "updated_at") private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() { createdAt = LocalDateTime.now(); updatedAt = LocalDateTime.now(); }
    @PreUpdate
    protected void onUpdate() { updatedAt = LocalDateTime.now(); }
}
