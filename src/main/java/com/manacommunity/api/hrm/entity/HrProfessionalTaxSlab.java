package com.manacommunity.api.hrm.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One professional-tax band for a state. A band applies when the month's gross is between
 * {@code minMonthlyGross} and {@code maxMonthlyGross} (both inclusive; null max = no upper limit).
 * Rows with a gender apply only to that gender; rows without one apply to everyone else.
 */
@Entity
@Table(name = "hr_professional_tax_slabs")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class HrProfessionalTaxSlab {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "state_code", nullable = false, length = 5) private String stateCode;
    @Column(name = "gender", length = 10) private String gender;
    @Column(name = "min_monthly_gross", nullable = false, precision = 14, scale = 2) private BigDecimal minMonthlyGross;
    @Column(name = "max_monthly_gross", precision = 14, scale = 2) private BigDecimal maxMonthlyGross;
    @Column(name = "monthly_tax", nullable = false, precision = 10, scale = 2) private BigDecimal monthlyTax;
    /** Amount charged in February instead of {@code monthlyTax}, where a state collects the annual balance then. */
    @Column(name = "february_tax", precision = 10, scale = 2) private BigDecimal februaryTax;
    @Column(name = "effective_from", nullable = false) private LocalDate effectiveFrom;
    @Column(name = "is_active", nullable = false) @Builder.Default private Boolean isActive = true;
}
