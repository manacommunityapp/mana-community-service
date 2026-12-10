package com.manacommunity.api.offers.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "co_demand_pool")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CoDemandPool {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false) private Long communityId;
    @Column(nullable = false, length = 160) private String title;
    @Column(length = 40) private String category;
    @Column(name = "target_product", nullable = false, length = 200) private String targetProduct;
    @Column(length = 1000) private String description;
    @Column(name = "regular_price", nullable = false, precision = 12, scale = 2) private BigDecimal regularPrice;
    @Column(name = "discounted_price", nullable = false, precision = 12, scale = 2) private BigDecimal discountedPrice;
    @Column(name = "target_count", nullable = false) private int targetCount;
    @Column(nullable = false) private LocalDate deadline;
    @Column(name = "created_by", nullable = false) private Long createdBy;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
}
