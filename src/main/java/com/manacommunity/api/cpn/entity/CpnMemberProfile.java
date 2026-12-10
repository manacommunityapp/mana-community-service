package com.manacommunity.api.cpn.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "cpn_member_profiles")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CpnMemberProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "alumni_of_community_id")
    private Long alumniOfCommunityId;

    @Column(name = "is_alumni", nullable = false)
    @Builder.Default
    private Boolean isAlumni = false;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "flat_label", length = 60)
    private String flatLabel;

    @Column(length = 200)
    private String headline;

    @Column(length = 150)
    private String company;

    @Column(name = "role_title", length = 150)
    private String roleTitle;

    @Column(length = 100)
    private String domain;

    @Column(columnDefinition = "TEXT")
    private String skills;

    @Column(name = "years_experience", nullable = false)
    @Builder.Default
    private Integer yearsExperience = 0;

    @Column(name = "mentorship_available", nullable = false)
    @Builder.Default
    private Boolean mentorshipAvailable = false;

    @Column(name = "open_to_referrals", nullable = false)
    @Builder.Default
    private Boolean openToReferrals = false;

    @Column(name = "verified_tenure_months", nullable = false)
    @Builder.Default
    private Integer verifiedTenureMonths = 0;

    @Column(name = "reputation_score", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal reputationScore = BigDecimal.valueOf(50.00);

    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
