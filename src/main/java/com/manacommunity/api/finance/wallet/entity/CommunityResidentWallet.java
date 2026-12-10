package com.manacommunity.api.finance.wallet.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "community_resident_wallets",
       uniqueConstraints = @UniqueConstraint(columnNames = {"resident_id","community_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CommunityResidentWallet {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "resident_id", nullable = false)
    private Long residentId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal balance = BigDecimal.ZERO;

    /** The part of the balance kept for maintenance bills. The rest is a general advance. */
    @Column(name = "maintenance_balance", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal maintenanceBalance = BigDecimal.ZERO;

    @Column(name = "credit_limit", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal creditLimit = BigDecimal.ZERO;

    @Column(nullable = false, length = 10)
    @Builder.Default
    private String currency = "INR";

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "ACTIVE";

    @Column(name = "upi_virtual_id", length = 100)
    private String upiVirtualId;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    /** The maintenance advance, never more than what is actually in the wallet. */
    public BigDecimal maintenanceAdvance() {
        BigDecimal kept = maintenanceBalance == null ? BigDecimal.ZERO : maintenanceBalance;
        return kept.min(balance).max(BigDecimal.ZERO);
    }

    /** What can be spent on anything. */
    public BigDecimal generalAdvance() {
        return balance.subtract(maintenanceAdvance()).max(BigDecimal.ZERO);
    }
}
