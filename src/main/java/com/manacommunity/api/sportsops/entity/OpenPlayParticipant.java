package com.manacommunity.api.sportsops.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.Instant;

@Entity
@Table(name = "open_play_participant")
@Data
public class OpenPlayParticipant {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "session_id", nullable = false) private Long sessionId;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(name = "joined_at") private Instant joinedAt = Instant.now();
    @Column private Boolean confirmed = false;
    @Column(nullable = false, length = 24) private String status = "JOINED";
    @Column(name = "is_external", nullable = false) private Boolean isExternal = false;
    @Column(name = "waitlist_position") private Integer waitlistPosition;
    @Column(name = "gate_pass_code", length = 48) private String gatePassCode;
    @Column(name = "gate_pass_expires_at") private Instant gatePassExpiresAt;
    @Column(name = "hold_expires_at") private Instant holdExpiresAt;
    @Column(name = "payment_order_id") private Long paymentOrderId;
}
