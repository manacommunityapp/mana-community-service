package com.manacommunity.api.cfbos.wallet.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A resident adding money to their Mana Pay wallet. Created PENDING for the amount they ask for, paid
 * through the shared checkout (MANA_PAY_TOPUP), and credited to the wallet once, when the gateway confirms.
 */
@Entity
@Table(name = "mana_pay_topups")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ManaPayTopup {

    public enum Status { PENDING, CREDITED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "amount", precision = 18, scale = 2, nullable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.PENDING;

    @Column(name = "payment_order_id")
    private Long paymentOrderId;

    @Column(name = "gateway_payment_id", length = 100)
    private String gatewayPaymentId;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "credited_at")
    private LocalDateTime creditedAt;
}
