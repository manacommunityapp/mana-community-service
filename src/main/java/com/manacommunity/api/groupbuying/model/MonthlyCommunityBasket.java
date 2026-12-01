package com.manacommunity.api.groupbuying.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "monthly_community_basket")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MonthlyCommunityBasket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 200)
    private String title;

    @Column(name = "month_label", length = 40)
    private String monthLabel;

    @Column(length = 80)
    private String category;

    @Column(length = 255)
    private String tagline;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "items_json", columnDefinition = "TEXT")
    private String itemsJson;

    @Column(name = "mrp_total", precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal mrpTotal = BigDecimal.ZERO;

    @Column(name = "group_price", precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal groupPrice = BigDecimal.ZERO;

    @Column(name = "total_savings", precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalSavings = BigDecimal.ZERO;

    @Column(name = "target_families")
    @Builder.Default
    private Integer targetFamilies = 25;

    @Column(name = "committed_families")
    @Builder.Default
    private Integer committedFamilies = 0;

    @Column(length = 30)
    @Builder.Default
    private String status = "OPEN";

    @Column(name = "delivery_date", length = 40)
    private String deliveryDate;

    @Column(name = "cutoff_date", length = 40)
    private String cutoffDate;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
