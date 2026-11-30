package com.manacommunity.api.freshkitchen.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity(name = "FreshKitchenSubscriptionPause")
@Table(name = "fresh_subscription_pause")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshSubscriptionPause {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "basket_id", nullable = false)
    private DailyBasket basket;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "pause_from", nullable = false)
    private LocalDate pauseFrom;

    @Column(name = "pause_until", nullable = false)
    private LocalDate pauseUntil;

    @Column(length = 255)
    private String reason;

    @Column(name = "extended_days", nullable = false)
    @Builder.Default
    private Integer extendedDays = 0;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "ACTIVE";

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
