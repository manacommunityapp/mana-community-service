package com.manacommunity.api.polling.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Decoupled anonymous poll ballot receipt: links optionId + salted SHA-256 nullifier +
 * verification receipt code, with NO userId or flatId column.
 */
@Entity
@Table(
    name = "poll_secret_receipt",
    uniqueConstraints = @UniqueConstraint(name = "uq_poll_secret_nullifier", columnNames = {"poll_id", "nullifier_hash", "option_id"})
)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PollSecretReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "poll_id", nullable = false)
    private Long pollId;

    @Column(name = "option_id", nullable = false)
    private Long optionId;

    @Column(name = "nullifier_hash", nullable = false, length = 128)
    private String nullifierHash;

    @Column(name = "receipt_code", nullable = false, length = 32)
    private String receiptCode;

    @Column(name = "weight_applied", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal weightApplied = BigDecimal.ONE;

    @Column(name = "eligibility_snapshot", columnDefinition = "TEXT")
    private String eligibilitySnapshot;

    @CreationTimestamp
    @Column(name = "cast_at", updatable = false)
    private OffsetDateTime castAt;
}
