package com.manacommunity.api.cfbos.accounting.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * What an account held at the start of a year that is now closed. {@link Account#getOpeningBalance()} is the start of the
 * first year that is still open, so closing a year keeps the year's own figure here before moving that one on.
 */
@Entity
@Table(name = "cfbos_year_opening_balance",
        uniqueConstraints = @UniqueConstraint(columnNames = {"fiscal_year_id", "account_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class YearOpeningBalance {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "fiscal_year_id", nullable = false)
    private Long fiscalYearId;
    @Column(name = "account_id", nullable = false)
    private Long accountId;
    @Column(precision = 18, scale = 2, nullable = false)
    private BigDecimal amount;
}
