package com.manacommunity.api.offers.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "co_coupon")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CoCoupon {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false) private Long communityId;
    @Column(name = "business_id") private Long businessId;
    @Column(nullable = false, length = 30) private String code;
    @Column(nullable = false, length = 160) private String title;
    @Column(name = "discount_type", nullable = false, length = 20) private String discountType;
    @Column(name = "discount_value", nullable = false, precision = 12, scale = 2) private BigDecimal discountValue;
    @Column(name = "min_order", precision = 12, scale = 2) private BigDecimal minOrder;
    @Column(name = "max_discount", precision = 12, scale = 2) private BigDecimal maxDiscount;
    @Column(name = "valid_until", nullable = false) private LocalDate validUntil;
    @Column(nullable = false) private boolean active;
}
