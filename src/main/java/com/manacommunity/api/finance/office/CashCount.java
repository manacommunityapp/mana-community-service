package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** The cash actually counted in the box, against what the books say should be there. */
@Entity
@Table(name = "cash_count")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CashCount {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "counted_at", nullable = false)
    private LocalDateTime countedAt;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal counted;

    @Column(name = "book_balance", nullable = false, precision = 14, scale = 2)
    private BigDecimal bookBalance;

    /** Counted minus books: negative means cash is short. */
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal difference;

    @Column(length = 300)
    private String note;

    @Column(name = "counted_by", length = 150)
    private String countedBy;
}
