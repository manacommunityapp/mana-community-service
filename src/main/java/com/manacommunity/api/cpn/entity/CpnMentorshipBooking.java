package com.manacommunity.api.cpn.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "cpn_mentorship_bookings")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CpnMentorshipBooking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "mentor_profile_id", nullable = false)
    private Long mentorProfileId;

    @Column(name = "mentor_user_id", nullable = false)
    private Long mentorUserId;

    @Column(name = "mentee_user_id", nullable = false)
    private Long menteeUserId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 250)
    private String topic;

    @Column(name = "preferred_slot", length = 120)
    private String preferredSlot;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "REQUESTED"; // REQUESTED | ACCEPTED | COMPLETED | DECLINED

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
