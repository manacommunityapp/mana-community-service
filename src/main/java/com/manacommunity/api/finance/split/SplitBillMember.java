package com.manacommunity.api.finance.split;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "split_bill_member")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SplitBillMember {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "split_id", nullable = false)
    private SplitBill split;

    @Column(name = "member_user_id")
    private Long memberUserId;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(length = 30)
    private String flat;

    @Column(name = "share_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal shareAmount;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "PENDING";

    @Column(name = "paid_at")
    private LocalDateTime paidAt;
}
