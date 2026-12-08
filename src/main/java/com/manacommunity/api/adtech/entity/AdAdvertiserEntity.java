package com.manacommunity.api.adtech.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ad_advertisers", schema = "adtech")
@Getter
@Setter
@NoArgsConstructor
public class AdAdvertiserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "advertiser_id", nullable = false, unique = true)
    private UUID advertiserId;

    @Column(name = "company_name", nullable = false, length = 255)
    private String companyName;

    @Column(name = "brand_name", nullable = false, length = 255)
    private String brandName;

    @Column(name = "contact_name", nullable = false, length = 200)
    private String contactName;

    @Column(name = "contact_email", nullable = false, length = 255)
    private String contactEmail;

    @Column(name = "contact_phone", nullable = false, length = 50)
    private String contactPhone;

    @Column(name = "website_url", length = 500)
    private String websiteUrl;

    @Column(name = "business_category", length = 120)
    private String businessCategory;

    @Column(name = "status", nullable = false, length = 30)
    private String status = "PROSPECT";

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
