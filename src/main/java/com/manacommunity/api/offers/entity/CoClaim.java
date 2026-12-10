package com.manacommunity.api.offers.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "co_claim")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CoClaim {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false) private Long communityId;
    @Column(name = "offer_id", nullable = false) private Long offerId;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(name = "voucher_code", nullable = false, length = 20, unique = true) private String voucherCode;
    @Column(name = "counter_pin", nullable = false, length = 6) private String counterPin;
    @Column(name = "claimed_at", nullable = false) private LocalDateTime claimedAt;
    @Column(name = "redeemed_at") private LocalDateTime redeemedAt;
    @Column(name = "redeemed_by") private Long redeemedBy;
}
