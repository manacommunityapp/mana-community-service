package com.manacommunity.api.staff.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_checkpoint_qr_token",
    uniqueConstraints = @UniqueConstraint(name = "uk_checkpoint_date", columnNames = {"community_id","location_id","token_date"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CheckpointQrToken {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long communityId;

    @Column(nullable = false)
    private Long locationId;

    @Column(length = 100)
    private String locationName;

    @Column(nullable = false)
    private LocalDate tokenDate;

    /** HMAC-SHA256(secret, locationId|date) in hex. */
    @Column(nullable = false, length = 64)
    private String tokenHash;

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
