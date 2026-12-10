package com.manacommunity.api.offers.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "co_business")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CoBusiness {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false) private Long communityId;
    @Column(nullable = false, length = 160) private String name;
    @Column(name = "category_code", nullable = false, length = 30) private String categoryCode;
    @Column(length = 200) private String tagline;
    @Column(length = 2000) private String description;
    @Column(length = 300) private String address;
    @Column(length = 20) private String phone;
    @Column(name = "opening_hours", length = 120) private String openingHours;
    @Column(name = "society_discount", length = 120) private String societyDiscount;
    @Column(nullable = false) private boolean active;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
}
