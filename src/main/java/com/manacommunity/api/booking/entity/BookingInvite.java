package com.manacommunity.api.booking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A neighbour a resident has invited to share a booking, such as a game partner. */
@Entity
@Table(name = "booking_invite")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class BookingInvite {

    public enum Status { INVITED, ACCEPTED, DECLINED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false)
    private Long bookingId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "inviter_id", nullable = false)
    private Long inviterId;

    @Column(name = "invitee_id", nullable = false)
    private Long inviteeId;

    @Column(name = "invitee_name", length = 150)
    private String inviteeName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "invited_at", nullable = false)
    private LocalDateTime invitedAt;

    @Column(name = "responded_at")
    private LocalDateTime respondedAt;
}
