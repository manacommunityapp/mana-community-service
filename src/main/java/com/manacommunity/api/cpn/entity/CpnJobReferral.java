package com.manacommunity.api.cpn.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "cpn_job_referrals")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CpnJobReferral {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "posted_by_user_id", nullable = false)
    private Long postedByUserId;

    @Column(name = "posted_by_name", length = 150)
    private String postedByName;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 150)
    private String company;

    @Column(length = 150)
    private String location;

    @Column(name = "job_type", nullable = false, length = 50)
    @Builder.Default
    private String jobType = "FULL_TIME";

    @Column(length = 100)
    private String domain;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "apply_url", length = 500)
    private String applyUrl;

    @Column(name = "referral_count", nullable = false)
    @Builder.Default
    private Integer referralCount = 0;

    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
