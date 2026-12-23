package com.manacommunity.api.hrm.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

/** Standard deduction, section 87A rebate and cess for one financial year and regime. */
@Entity
@Table(name = "hr_income_tax_rules",
    uniqueConstraints = @UniqueConstraint(columnNames = {"financial_year", "regime"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class HrIncomeTaxRule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "financial_year", nullable = false, length = 7) private String financialYear;
    @Column(name = "regime", nullable = false, length = 10) private String regime;
    @Column(name = "standard_deduction", nullable = false, precision = 14, scale = 2) private BigDecimal standardDeduction;
    /** Taxable income up to which the 87A rebate applies. */
    @Column(name = "rebate_income_limit", nullable = false, precision = 14, scale = 2) private BigDecimal rebateIncomeLimit;
    @Column(name = "rebate_max", nullable = false, precision = 14, scale = 2) private BigDecimal rebateMax;
    /** When true, tax just above the rebate limit is capped at the income over the limit (marginal relief). */
    @Column(name = "rebate_marginal_relief", nullable = false) @Builder.Default private Boolean rebateMarginalRelief = false;
    @Column(name = "cess_rate", nullable = false, precision = 6, scale = 4) private BigDecimal cessRate;
    /** Old regime only: cap on section 80C deductions (employee PF counts towards it). */
    @Column(name = "max_80c", precision = 14, scale = 2) private BigDecimal max80c;
    /** Old regime only: cap on interest on a self-occupied home loan. */
    @Column(name = "max_home_loan_interest", precision = 14, scale = 2) private BigDecimal maxHomeLoanInterest;
}
