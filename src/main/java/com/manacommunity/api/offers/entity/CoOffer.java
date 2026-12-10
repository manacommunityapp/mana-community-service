package com.manacommunity.api.offers.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "co_offer")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CoOffer {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false) private Long communityId;
    @Column(name = "business_id", nullable = false) private Long businessId;
    @Column(nullable = false, length = 160) private String title;
    @Column(length = 200) private String tagline;
    @Column(length = 2000) private String description;
    @Column(name = "deal_type", nullable = false, length = 30) private String dealType;
    @Column(name = "discount_percentage", precision = 5, scale = 2) private BigDecimal discountPercentage;
    @Column(name = "original_price", precision = 12, scale = 2) private BigDecimal originalPrice;
    @Column(name = "community_price", precision = 12, scale = 2) private BigDecimal communityPrice;
    @Column(name = "valid_until", nullable = false) private LocalDate validUntil;
    @Column(name = "max_claims") private Integer maxClaims;
    @Column(length = 2000) private String terms;
    @Column(nullable = false) private boolean active;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
}
