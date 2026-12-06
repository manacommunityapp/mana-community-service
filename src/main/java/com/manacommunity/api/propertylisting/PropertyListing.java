package com.manacommunity.api.propertylisting;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** A flat or room a resident offers for rent, for sale or as a paying guest place. */
@Entity
@Table(name = "property_listing")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class PropertyListing {

    public enum Kind { RENT, SALE, PG }

    public enum Status { ACTIVE, CLOSED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "owner_name", length = 150)
    private String ownerName;

    @Column(name = "flat_label", length = 60)
    private String flatLabel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 2000)
    private String description;

    /** Monthly rent, the sale price or the monthly PG charge. */
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal price;

    @Column(precision = 14, scale = 2)
    private BigDecimal deposit;

    private Integer bedrooms;

    private Integer bathrooms;

    @Column(name = "area_sqft")
    private Integer areaSqft;

    /** UNFURNISHED, SEMI or FULL. */
    @Column(length = 12)
    private String furnishing;

    @Column(name = "available_from")
    private LocalDate availableFrom;

    /** Uploaded image links, one per line. */
    @Column(name = "image_urls", length = 2000)
    private String imageUrls;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Version
    @Column(nullable = false)
    private Long version;
}
