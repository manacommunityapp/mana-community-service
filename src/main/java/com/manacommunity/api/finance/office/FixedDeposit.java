package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** A fixed deposit the society holds with a bank. */
@Entity
@Table(name = "fixed_deposit")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class FixedDeposit {

    public enum Status { ACTIVE, MATURED, CLOSED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "bank_name", nullable = false, length = 120)
    private String bankName;

    /** The deposit receipt number or the last digits of the account; never the full account number. */
    @Column(name = "account_ref", length = 40)
    private String accountRef;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal principal;

    /** Per year, in percent. */
    @Column(name = "interest_rate", nullable = false, precision = 6, scale = 3)
    private BigDecimal interestRate;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "maturity_date", nullable = false)
    private LocalDate maturityDate;

    /** SIMPLE, MONTHLY, QUARTERLY, HALF_YEARLY or YEARLY. */
    @Column(nullable = false, length = 12)
    private String compounding;

    @Column(length = 150)
    private String purpose;

    @Column(name = "auto_renew", nullable = false)
    private boolean autoRenew;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status;

    @Column(name = "closed_on")
    private LocalDate closedOn;

    @Column(name = "closed_amount", precision = 14, scale = 2)
    private BigDecimal closedAmount;

    @Column(length = 300)
    private String notes;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Version
    @Column(nullable = false)
    private Long version;
}
