package com.manacommunity.api.adtech.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ad_campaign_activations", schema = "adtech")
@Getter
@Setter
@NoArgsConstructor
public class AdCampaignActivationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "activation_id", nullable = false, unique = true)
    private UUID activationId;

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "activation_type", nullable = false, length = 50)
    private String activationType;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "expected_attendance")
    private Integer expectedAttendance;

    @Column(name = "actual_attendance")
    private Integer actualAttendance;

    @Column(name = "status", nullable = false, length = 30)
    private String status = "SCHEDULED";

    @Column(name = "operational_notes", columnDefinition = "TEXT")
    private String operationalNotes;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
