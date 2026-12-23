package com.manacommunity.api.hrm.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * An employee's declared deductions for one financial year. They reduce TDS only under the OLD regime;
 * the amounts are declarations, so HR should collect proof before the year's last payroll.
 */
@Entity
@Table(name = "hr_tax_declarations",
    uniqueConstraints = @UniqueConstraint(columnNames = {"employee_id", "financial_year"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class HrTaxDeclaration {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "organization_id", nullable = false) private Long organizationId;
    @Column(name = "employee_id", nullable = false) private Long employeeId;
    @Column(name = "financial_year", nullable = false, length = 7) private String financialYear;
    @Column(name = "section_80c", precision = 14, scale = 2) @Builder.Default private BigDecimal section80c = BigDecimal.ZERO;
    @Column(name = "section_80d", precision = 14, scale = 2) @Builder.Default private BigDecimal section80d = BigDecimal.ZERO;
    @Column(name = "hra_exemption", precision = 14, scale = 2) @Builder.Default private BigDecimal hraExemption = BigDecimal.ZERO;
    @Column(name = "home_loan_interest", precision = 14, scale = 2) @Builder.Default private BigDecimal homeLoanInterest = BigDecimal.ZERO;
    @Column(name = "other_deductions", precision = 14, scale = 2) @Builder.Default private BigDecimal otherDeductions = BigDecimal.ZERO;
    @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;
    @Column(name = "updated_at") private LocalDateTime updatedAt;
    @PrePersist protected void onCreate() { createdAt = LocalDateTime.now(); updatedAt = createdAt; }
    @PreUpdate protected void onUpdate() { updatedAt = LocalDateTime.now(); }
}
