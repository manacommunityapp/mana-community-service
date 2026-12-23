package com.manacommunity.api.hrm.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

/** One income-tax band for a financial year (e.g. "2026-27") and regime (NEW or OLD). */
@Entity
@Table(name = "hr_income_tax_slabs")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class HrIncomeTaxSlab {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "financial_year", nullable = false, length = 7) private String financialYear;
    @Column(name = "regime", nullable = false, length = 10) private String regime;
    @Column(name = "lower_limit", nullable = false, precision = 14, scale = 2) private BigDecimal lowerLimit;
    @Column(name = "upper_limit", precision = 14, scale = 2) private BigDecimal upperLimit;
    @Column(name = "rate", nullable = false, precision = 6, scale = 4) private BigDecimal rate;
}
