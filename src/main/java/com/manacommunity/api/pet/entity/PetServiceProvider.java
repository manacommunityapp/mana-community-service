package com.manacommunity.api.pet.entity;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "pet_service_provider", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false, onlyExplicitlyIncluded = true)
public class PetServiceProvider extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "service_type", nullable = false, length = 40)
    private String serviceType;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "contact_number", nullable = false, length = 30)
    private String contactNumber;

    @Column(length = 150)
    private String email;

    @Column(name = "clinic_address", length = 300)
    private String clinicOrAddress;

    @Column(name = "price_range", nullable = false, length = 80)
    @Builder.Default
    private String priceRange = "₹500 - ₹1500";

    @Column(name = "base_price", nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal basePrice = BigDecimal.valueOf(500);

    @Column(nullable = false, precision = 3, scale = 2)
    @Builder.Default
    private BigDecimal rating = new BigDecimal("4.50");

    @Column(name = "review_count", nullable = false)
    @Builder.Default
    private Integer reviewCount = 0;

    @Column(name = "photo_url", length = 500)
    private String photoUrl;

    @Column(name = "is_verified", nullable = false)
    @Builder.Default
    private boolean isVerified = true;

    @Column(name = "is_available", nullable = false)
    @Builder.Default
    private boolean isAvailable = true;

    @Column(name = "available_hours", length = 120)
    private String availableHours;
}
