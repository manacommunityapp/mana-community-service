package com.manacommunity.api.socialcircle.entity;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.vendor.entity.VmsVendor;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "kitty_vendor_package", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KittyPartyVendorPackage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_id")
    private VmsVendor vendor;

    @Column(name = "category", nullable = false, length = 50)
    private String category; // CATERING, CAKES_DESSERTS, BALLOON_DECOR, EMCEE_ENTERTAINMENT, PHOTOGRAPHY, OTHER

    @Column(name = "package_name", nullable = false, length = 200)
    private String packageName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "price_range", length = 100)
    private String priceRange;

    @Column(name = "unit_price", precision = 14, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "pricing_unit", nullable = false, length = 20)
    @Builder.Default
    private String pricingUnit = "FIXED"; // FIXED, PER_GUEST

    @Column(name = "gst_rate", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal gstRate = BigDecimal.ZERO;

    @Column(name = "platform_fee_percent", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal platformFeePercent = BigDecimal.ZERO;

    @Column(name = "hsn_sac_code", length = 20)
    private String hsnSacCode;

    @Column(name = "contact_person", length = 100)
    private String contactPerson;

    @Column(name = "contact_phone", length = 30)
    private String contactPhone;

    @Column(name = "sample_menu", columnDefinition = "TEXT")
    private String sampleMenu;

    @Column(name = "rating", precision = 3, scale = 2)
    @Builder.Default
    private BigDecimal rating = BigDecimal.valueOf(4.80);

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
